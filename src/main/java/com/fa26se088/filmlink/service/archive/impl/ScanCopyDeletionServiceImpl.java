package com.fa26se088.filmlink.service.archive.impl;

import com.fa26se088.filmlink.dto.archive.request.ConfirmScanCopyDeletionsRequest;
import com.fa26se088.filmlink.dto.archive.request.SearchAdminScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.request.SearchScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.response.AdminScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.archive.ScanCopyDeletion;
import com.fa26se088.filmlink.entity.archive.enums.ScanCopyDeletionState;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.archive.ScanCopyDeletionRepository;
import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.DeletionRow;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.DeliveredOrder;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.LabOrder;
import com.fa26se088.filmlink.service.archive.impl.ScanCopyDeletionReader.Reminder;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScanCopyDeletionServiceImpl implements ScanCopyDeletionService {

  /** CR-01. */
  private static final int DEFAULT_PAGE_SIZE = 20;

  /** CR-04: ngày nhắc và ngày hạn trong thông báo tính theo giờ Việt Nam. */
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(VIETNAM);

  private final ScanCopyDeletionRepository scanCopyDeletionRepository;
  private final ScanCopyDeletionReader scanCopyDeletionReader;
  private final LabAccessService labAccessService;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  /**
   * UC75, BR-65: {@code due_at} chốt lúc tạo nên đổi {@code LAB_SCAN_RETENTION_DAYS} không ảnh
   * hưởng đơn đã có nghĩa vụ.
   */
  @Override
  @Transactional
  public int createMissingObligations() {
    Duration retention =
        Duration.ofDays(
            systemParameterService.getInteger(SystemParameterKey.LAB_SCAN_RETENTION_DAYS));
    int created = 0;
    for (DeliveredOrder order : scanCopyDeletionReader.findDeliveredOrdersWithoutObligation()) {
      created +=
          scanCopyDeletionRepository.insertIfAbsent(
              order.orderId(), order.filmLabId(), order.deliveredAt().plus(retention));
    }
    return created;
  }

  /**
   * UC75, BR-65, BR-25: mỗi đơn một transaction; đơn lỗi thì log và nhắc tiếp các đơn còn lại. Điều
   * kiện được kiểm lại sau khi khoá dòng, nên hai instance cùng chạy cũng chỉ nhắc một lần.
   */
  @Override
  public int remindDue() {
    Instant now = clock.instant();
    Instant startOfDay = now.atZone(VIETNAM).toLocalDate().atStartOfDay(VIETNAM).toInstant();
    int reminded = 0;
    for (Reminder reminder : scanCopyDeletionReader.findReminders(now, startOfDay)) {
      try {
        if (Boolean.TRUE.equals(
            transactionTemplate.execute(status -> remind(reminder, now, startOfDay)))) {
          reminded++;
        }
      } catch (RuntimeException ex) {
        log.warn("Could not send MSG44 for scan copy deletion {}", reminder.deletionId(), ex);
      }
    }
    return reminded;
  }

  private boolean remind(Reminder reminder, Instant now, Instant startOfDay) {
    ScanCopyDeletion deletion =
        scanCopyDeletionRepository.findByIdForUpdate(reminder.deletionId()).orElse(null);
    if (deletion == null
        || deletion.getConfirmedAt() != null
        || (deletion.getLastRemindedAt() != null
            && !deletion.getLastRemindedAt().isBefore(startOfDay))) {
      return false;
    }
    deletion.setReminderCount((short) (deletion.getReminderCount() + 1));
    deletion.setLastRemindedAt(now);
    scanCopyDeletionRepository.save(deletion);
    // MSG44
    eventPublisher.publishEvent(
        new NotificationEvent(
            reminder.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đã hết thời hạn lưu ảnh scan của đơn " + reminder.orderCode(),
            "Bản sao ảnh scan của đơn "
                + reminder.orderCode()
                + " có hạn xoá là ngày "
                + DATE.format(reminder.dueAt())
                + ". Vui lòng xoá và xác nhận trong trang quản lý lab.",
            null));
    return true;
  }

  /** UC75, CR-14: chỉ đơn của lab thuộc chủ lab đang đăng nhập. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<ScanCopyDeletionResponse> getMyDeletions(
      Long ownerAccountId, SearchScanCopyDeletionRequest request) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    Instant now = clock.instant();
    ScanCopyDeletionState state =
        request.state() == null ? ScanCopyDeletionState.ALL : request.state();
    return PageResponse.from(
        scanCopyDeletionReader.search(
            lab.getId(), state, now, pageRequest(request.page(), request.size())),
        row -> toResponse(row, now));
  }

  /**
   * UC75, BR-65, BR-25, BR-32: chỉ xác nhận được đơn của lab mình, đã tới hạn, chưa xác nhận, không
   * có khiếu nại đang mở. Có đơn sai → 409 {@code SCAN_DELETION_NOT_CONFIRMABLE}, không ghi gì. Đơn
   * không tồn tại và đơn của lab khác có cùng lý do {@code NOT_FOUND} (CR-14). Mỗi đơn một audit.
   */
  @Override
  @Transactional
  public List<ScanCopyDeletionResponse> confirm(
      Long ownerAccountId, ConfirmScanCopyDeletionsRequest request) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    List<Long> orderIds = request.orderIds().stream().distinct().toList();
    Instant now = clock.instant();
    Map<Long, ScanCopyDeletion> deletions =
        scanCopyDeletionRepository.findByLabAndOrdersForUpdate(lab.getId(), orderIds).stream()
            .collect(Collectors.toMap(ScanCopyDeletion::getServiceOrderId, Function.identity()));
    requireConfirmable(
        orderIds, deletions, scanCopyDeletionReader.findLabOrders(lab.getId(), orderIds), now);

    for (ScanCopyDeletion deletion : deletions.values()) {
      deletion.setConfirmedAt(now);
      deletion.setConfirmedByAccountId(ownerAccountId);
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.SCAN_COPY_DELETION_CONFIRMED,
              AuditTargetType.SERVICE_ORDER,
              deletion.getServiceOrderId(),
              request.note(),
              null,
              Map.of(
                  "filmLabId", deletion.getFilmLabId(),
                  "dueAt", deletion.getDueAt().toString(),
                  "confirmedAt", now.toString())));
    }
    scanCopyDeletionRepository.saveAllAndFlush(deletions.values());
    return scanCopyDeletionReader.findByOrders(orderIds).stream()
        .map(row -> toResponse(row, now))
        .toList();
  }

  private static void requireConfirmable(
      List<Long> orderIds,
      Map<Long, ScanCopyDeletion> deletions,
      Map<Long, LabOrder> labOrders,
      Instant now) {
    List<NotConfirmableOrder> invalid = new ArrayList<>();
    for (Long orderId : orderIds) {
      LabOrder order = labOrders.get(orderId);
      ScanCopyDeletion deletion = deletions.get(orderId);
      NotConfirmableReason reason = null;
      if (order == null) {
        reason = NotConfirmableReason.NOT_FOUND;
      } else if (deletion == null || deletion.getDueAt().isAfter(now)) {
        reason = NotConfirmableReason.NOT_DUE;
      } else if (deletion.getConfirmedAt() != null) {
        reason = NotConfirmableReason.ALREADY_CONFIRMED;
      } else if (order.openComplaint()) {
        reason = NotConfirmableReason.OPEN_COMPLAINT;
      }
      if (reason != null) {
        invalid.add(
            new NotConfirmableOrder(orderId, order == null ? null : order.orderCode(), reason));
      }
    }
    if (!invalid.isEmpty()) {
      throw new BusinessException(
          ErrorCode.SCAN_DELETION_NOT_CONFIRMABLE,
          "Có "
              + invalid.size()
              + " đơn chưa thể xác nhận xoá bản sao scan; chưa đơn nào được ghi nhận.",
          Map.of("orders", invalid));
    }
  }

  /** UC75, BR-65: {@code overdueOnly} lọc đơn đã bị gắn cờ (trễ quá {@link #FLAG_AFTER}). */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminScanCopyDeletionResponse> searchForAdmin(
      SearchAdminScanCopyDeletionRequest request) {
    Instant now = clock.instant();
    ScanCopyDeletionState state =
        Boolean.TRUE.equals(request.overdueOnly())
            ? ScanCopyDeletionState.OVERDUE
            : ScanCopyDeletionState.ALL;
    return PageResponse.from(
        scanCopyDeletionReader.search(
            request.labId(), state, now, pageRequest(request.page(), request.size())),
        row ->
            new AdminScanCopyDeletionResponse(
                new AdminScanCopyDeletionResponse.LabRefResponse(row.labId(), row.labName()),
                row.orderId(),
                row.orderCode(),
                row.deliveredAt(),
                row.dueAt(),
                overdueDays(row, now),
                row.reminderCount(),
                row.confirmedAt(),
                row.sampleFrames(),
                row.openComplaint()));
  }

  private static PageRequest pageRequest(Integer page, Integer size) {
    return PageRequest.of(page == null ? 0 : page, size == null ? DEFAULT_PAGE_SIZE : size);
  }

  private static ScanCopyDeletionResponse toResponse(DeletionRow row, Instant now) {
    return new ScanCopyDeletionResponse(
        row.orderId(),
        row.orderCode(),
        row.deliveredAt(),
        row.dueAt(),
        overdueDays(row, now),
        row.reminderCount(),
        row.confirmedAt(),
        row.sampleFrames());
  }

  private static long overdueDays(DeletionRow row, Instant now) {
    return row.confirmedAt() != null || row.dueAt().isAfter(now)
        ? 0
        : Duration.between(row.dueAt(), now).toDays();
  }

  /** Một dòng trong property {@code orders} của lỗi {@code SCAN_DELETION_NOT_CONFIRMABLE}. */
  record NotConfirmableOrder(Long orderId, String orderCode, NotConfirmableReason reason) {}

  enum NotConfirmableReason {
    NOT_FOUND,
    NOT_DUE,
    ALREADY_CONFIRMED,
    OPEN_COMPLAINT
  }
}
