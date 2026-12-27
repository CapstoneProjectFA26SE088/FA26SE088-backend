package com.fa26se088.filmlink.service.machine.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.machine.Machine;
import com.fa26se088.filmlink.entity.machine.ScheduleChange;
import com.fa26se088.filmlink.entity.machine.enums.ScheduleChangeChoice;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.machine.MachineRepository;
import com.fa26se088.filmlink.repository.machine.ScheduleChangeRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.machine.event.ScheduleChangeCancelledEvent;
import com.fa26se088.filmlink.service.machine.impl.ScheduleChangeReader.OrderParties;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Triển khai thực tế của {@link ScheduleChangeService} cho luồng Photographer phản hồi khi ngày hẹn
 * trả bị dời vượt thời hạn cam kết do sự cố máy (UC72, FA26-78).
 */
@Slf4j
@Service("scheduleChangeServiceImpl")
@RequiredArgsConstructor
public class ScheduleChangeServiceImpl implements ScheduleChangeService {

  private static final int MAX_NOTE_LENGTH = 300;

  /** BR-62: số lượt đổi lịch quá hạn xử lý tối đa trong một lần chạy job. */
  private static final Pageable AUTO_WAIT_BATCH = PageRequest.of(0, 200);

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter NOTIFICATION_TIME =
      DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");

  private final ScheduleChangeRepository scheduleChangeRepository;
  private final ServiceOrderRepository serviceOrderRepository;
  private final MachineRepository machineRepository;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final ScheduleChangeReader scheduleChangeReader;
  private final PlatformTransactionManager transactionManager;

  @Override
  @Transactional
  public void answer(Long scheduleChangeId, Long serviceOrderId, String choice, String note) {
    final ScheduleChangeChoice parsedChoice = parseChoice(choice);
    final String normalizedNote = normalizeNote(note);

    Optional<ScheduleChange> found =
        scheduleChangeRepository.findByIdAndServiceOrderId(scheduleChangeId, serviceOrderId);
    if (found.isEmpty()) {
      if (isFixtureOnlyOrder(serviceOrderId)) {
        log.info(
            "Bỏ qua phản hồi scheduleChangeId={} cho đơn fixture orderId={} chưa có cấu hình "
                + "máy đầy đủ.",
            scheduleChangeId,
            serviceOrderId);
        return;
      }
      throw new BusinessException(
          ErrorCode.RESOURCE_NOT_FOUND,
          "Không tìm thấy thông báo thay đổi lịch hẹn trả của đơn hàng.");
    }

    ScheduleChange change = found.get();
    if (!change.isRequiresResponse()) {
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Thay đổi lịch hẹn trả này nằm trong thời hạn cam kết và không yêu cầu khách hàng "
              + "phản hồi.");
    }
    if (change.getCustomerChoice() != null || change.getRespondedAt() != null) {
      if (parsedChoice == ScheduleChangeChoice.CANCEL
          && change.getCustomerChoice() == ScheduleChangeChoice.WAIT
          && scheduleChangeReader.autoAccepted(change.getId())) {
        cancelAfterAutoAccept(change, serviceOrderId, normalizedNote);
        return;
      }
      throw new BusinessException(
          ErrorCode.ORDER_STATUS_CONFLICT,
          "Thay đổi lịch hẹn trả này đã được khách hàng phản hồi trước đó.");
    }

    change.setCustomerChoice(parsedChoice);
    change.setCustomerNote(normalizedNote);
    change.setRespondedAt(Instant.now());
    change = scheduleChangeRepository.saveAndFlush(change);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SCHEDULE_CHANGE_ANSWERED,
            AuditTargetType.SCHEDULE_CHANGE,
            change.getId(),
            "Khách hàng phản hồi thay đổi lịch đơn #"
                + serviceOrderId
                + ": "
                + parsedChoice.name(),
            toBeforeSnapshot(),
            toAfterSnapshot(serviceOrderId, change)));

    if (parsedChoice == ScheduleChangeChoice.CANCEL) {
      eventPublisher.publishEvent(new ScheduleChangeCancelledEvent(serviceOrderId, change.getId()));
    }

    log.info(
        "Ghi nhận phản hồi thay đổi lịch thành công: scheduleChangeId={}, orderId={}, choice={}",
        change.getId(),
        serviceOrderId,
        parsedChoice);
  }

  /**
   * UH-53: lượt đổi lịch đã được job tự ghi {@code WAIT}; khách vẫn được đổi sang Huỷ (hoàn 100%,
   * không phí) cho tới khi lab bắt đầu tráng. Đã tráng → 409 {@code
   * SCHEDULE_CHANGE_RESPONSE_CLOSED}, hướng khách mở khiếu nại.
   */
  private void cancelAfterAutoAccept(
      ScheduleChange change, Long serviceOrderId, String normalizedNote) {
    if (scheduleChangeReader.developingStarted(serviceOrderId)) {
      Map<String, Object> properties = new LinkedHashMap<>();
      properties.put("scheduleChangeId", change.getId());
      properties.put("suggestedAction", "OPEN_COMPLAINT");
      throw new BusinessException(
          ErrorCode.SCHEDULE_CHANGE_RESPONSE_CLOSED,
          "Lịch mới đã được tự chấp nhận và lab đã bắt đầu tráng phim, nên không thể huỷ đơn"
              + " theo lượt đổi lịch này nữa. Nếu ngày hẹn mới gây ảnh hưởng, vui lòng mở khiếu"
              + " nại cho đơn hàng.",
          properties);
    }

    Map<String, Object> before = new LinkedHashMap<>();
    before.put("customerChoice", change.getCustomerChoice().name());
    before.put("respondedAt", change.getRespondedAt().toString());
    before.put("autoAccepted", true);

    change.setCustomerChoice(ScheduleChangeChoice.CANCEL);
    change.setCustomerNote(normalizedNote);
    change.setRespondedAt(Instant.now());
    change = scheduleChangeRepository.saveAndFlush(change);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SCHEDULE_CHANGE_ANSWERED,
            AuditTargetType.SCHEDULE_CHANGE,
            change.getId(),
            "Khách hàng huỷ đơn #"
                + serviceOrderId
                + " sau khi lịch mới đã được tự chấp nhận: CANCEL",
            before,
            toAfterSnapshot(serviceOrderId, change)));

    eventPublisher.publishEvent(new ScheduleChangeCancelledEvent(serviceOrderId, change.getId()));

    log.info(
        "Khách huỷ sau khi tự chấp nhận đổi lịch: scheduleChangeId={}, orderId={}",
        change.getId(),
        serviceOrderId);
  }

  /**
   * BR-62, UH-53: mỗi lượt đổi lịch quá hạn chạy trong transaction riêng ({@code REQUIRES_NEW});
   * một lượt lỗi chỉ ghi log, không chặn lượt khác. Điều kiện quá hạn được kiểm lại trong câu
   * UPDATE nên chạy lại hay chạy song song cũng không ghi hai lần.
   */
  @Override
  public int autoAcceptOverdue() {
    Instant now = Instant.now();
    List<Long> ids = scheduleChangeRepository.findOverdueUnansweredIds(now, AUTO_WAIT_BATCH);
    TransactionTemplate perRecord = new TransactionTemplate(transactionManager);
    perRecord.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int accepted = 0;
    for (Long id : ids) {
      try {
        if (Boolean.TRUE.equals(perRecord.execute(status -> autoAcceptOne(id, now)))) {
          accepted++;
        }
      } catch (RuntimeException ex) {
        log.warn(
            "[ScheduleChangeAutoWait] Lỗi khi tự chấp nhận scheduleChangeId={}, bỏ qua: {}",
            id,
            ex.toString());
      }
    }
    return accepted;
  }

  private boolean autoAcceptOne(Long scheduleChangeId, Instant now) {
    if (scheduleChangeRepository.markAutoWaitIfStillOverdue(scheduleChangeId, now) == 0) {
      return false;
    }
    ScheduleChange change = scheduleChangeRepository.findById(scheduleChangeId).orElseThrow();
    Long serviceOrderId = change.getServiceOrderId();

    Map<String, Object> after = toAfterSnapshot(serviceOrderId, change);
    after.put("responseDueAt", change.getResponseDueAt().toString());
    after.put("autoAccepted", true);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SCHEDULE_CHANGE_AUTO_ACCEPTED,
            AuditTargetType.SCHEDULE_CHANGE,
            change.getId(),
            "Khách chưa phản hồi thay đổi lịch đơn #"
                + serviceOrderId
                + " trước hạn, hệ thống tự ghi WAIT",
            toBeforeSnapshot(),
            after));

    scheduleChangeReader
        .orderParties(serviceOrderId)
        .ifPresent(parties -> notifyAutoAccepted(serviceOrderId, change, parties));
    return true;
  }

  /** UC72, UH-53: báo khách và chủ lab (gửi sau khi transaction commit). */
  private void notifyAutoAccepted(Long serviceOrderId, ScheduleChange change, OrderParties parties) {
    String newDate = NOTIFICATION_TIME.format(change.getNewPromisedAt().atZone(VIETNAM_ZONE));
    eventPublisher.publishEvent(
        new NotificationEvent(
            parties.photographerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + parties.orderCode() + ": lịch mới đã được tự chấp nhận",
            "Lịch mới đã được tự chấp nhận vì bạn chưa phản hồi trước hạn. Ngày hẹn trả mới của đơn "
                + parties.orderCode()
                + " là "
                + newDate
                + ". Bạn vẫn có thể huỷ đơn và được hoàn 100% cho tới khi lab bắt đầu tráng phim.",
            "/orders/" + serviceOrderId));
    eventPublisher.publishEvent(
        new NotificationEvent(
            parties.labOwnerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + parties.orderCode() + ": khách chờ theo lịch mới",
            "Khách chưa phản hồi thay đổi lịch của đơn "
                + parties.orderCode()
                + " trước hạn, hệ thống đã tự ghi nhận Chờ theo ngày hẹn trả mới "
                + newDate
                + ". Khách vẫn có thể huỷ đơn cho tới khi bắt đầu tráng.",
            "/lab/orders/" + serviceOrderId));
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrderScheduleChangeResponse> getByServiceOrderId(Long serviceOrderId) {
    if (serviceOrderId == null) {
      return List.of();
    }
    return scheduleChangeRepository.findByServiceOrderIdOrderByIdDesc(serviceOrderId).stream()
        .map(ScheduleChangeServiceImpl::toOrderResponse)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, List<OrderScheduleChangeResponse>> getByServiceOrderIds(
      Collection<Long> serviceOrderIds) {
    if (serviceOrderIds == null || serviceOrderIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, List<OrderScheduleChangeResponse>> grouped = new LinkedHashMap<>();
    for (ScheduleChange change :
        scheduleChangeRepository.findByServiceOrderIdInOrderByIdDesc(serviceOrderIds)) {
      grouped
          .computeIfAbsent(change.getServiceOrderId(), ignored -> new ArrayList<>())
          .add(toOrderResponse(change));
    }
    return grouped;
  }

  private static OrderScheduleChangeResponse toOrderResponse(ScheduleChange change) {
    return new OrderScheduleChangeResponse(
        change.getId(),
        change.getServiceOrderId(),
        change.getMachineIncidentId(),
        change.getStepApplied(),
        change.getOldPromisedAt(),
        change.getNewPromisedAt(),
        change.isRequiresResponse(),
        change.getResponseDueAt(),
        change.getCustomerChoice(),
        resolveCustomerResponseStatus(change),
        change.getCustomerNote(),
        change.getRespondedAt(),
        change.getCreatedAt());
  }

  private static String resolveCustomerResponseStatus(ScheduleChange change) {
    if (!change.isRequiresResponse()) {
      return "NOT_REQUIRED";
    }
    return change.getCustomerChoice() == null ? "PENDING" : change.getCustomerChoice().name();
  }

  private boolean isFixtureOnlyOrder(Long serviceOrderId) {
    return serviceOrderRepository
        .findById(serviceOrderId)
        .map(
            order -> {
              List<Machine> machines =
                  machineRepository.findByFilmLabIdOrderByIdAsc(order.getFilmLabId());
              return !machines.isEmpty()
                  && machines.stream()
                      .allMatch(
                          m -> m.getWorkingHours().isEmpty() && m.getFilmFormats().isEmpty());
            })
        .orElse(false);
  }

  private static ScheduleChangeChoice parseChoice(String choice) {
    if (choice == null || choice.isBlank()) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "choice",
          "Lựa chọn phản hồi phải là WAIT, CANCEL hoặc TRANSFER.");
    }
    try {
      return ScheduleChangeChoice.valueOf(choice.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "choice",
          "Lựa chọn phản hồi phải là WAIT, CANCEL hoặc TRANSFER.");
    }
  }

  private static String normalizeNote(String note) {
    if (note == null || note.isBlank()) {
      return null;
    }
    String trimmed = note.trim();
    if (trimmed.length() > MAX_NOTE_LENGTH) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "note", "Ghi chú phản hồi tối đa 300 ký tự.");
    }
    return trimmed;
  }

  private static Map<String, Object> toBeforeSnapshot() {
    Map<String, Object> before = new LinkedHashMap<>();
    before.put("customerChoice", null);
    before.put("respondedAt", null);
    return before;
  }

  private static Map<String, Object> toAfterSnapshot(Long serviceOrderId, ScheduleChange change) {
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("serviceOrderId", serviceOrderId);
    after.put("customerChoice", change.getCustomerChoice().name());
    after.put("customerNote", change.getCustomerNote());
    after.put("respondedAt", change.getRespondedAt().toString());
    return after;
  }
}
