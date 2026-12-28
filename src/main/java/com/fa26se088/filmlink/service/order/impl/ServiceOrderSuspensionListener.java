package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.account.event.AccountLockedEvent;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * BR-36 (B1-17, UC11): domain account phát {@link AccountLockedEvent} / {@link
 * AccountUnlockedEvent} khi Admin khoá / mở khoá tài khoản; domain order tạm ngưng / tiếp tục các
 * Service Order đang mở của tài khoản đó. Không huỷ đơn, không hoàn tiền, không đụng payment.
 *
 * <p>Đơn "của tài khoản": tài khoản là Photographer của đơn, hoặc (role {@code FILM_LAB_OWNER}) là
 * chủ lab của đơn.
 *
 * <p>Propagation {@code REQUIRED} (khác {@code MANDATORY} của {@code onPaymentSucceeded} / {@code
 * onScheduleChangeCancelled}): bên phát (P-20) chưa có nên chưa biết có transaction hay không. Phát
 * trong transaction thì chạy chung, tạm ngưng đơn lỗi thì việc khoá tài khoản cũng rollback; phát
 * ngoài transaction thì listener tự mở transaction riêng (listener được gọi qua proxy).
 *
 * <p>Actor trong audit do {@code AuditLogService} lấy từ {@code SecurityContext} của thread phát
 * (Admin trong request khoá); {@code actorAccountId} của event được ghi thêm vào {@code after}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ServiceOrderSuspensionListener {

  /** BR-36: trạng thái "đang mở" bị tạm ngưng khi khoá tài khoản (mọi trạng thái trừ kết thúc). */
  static final Set<ServiceOrderStatus> SUSPENDABLE_STATUSES =
      Set.of(
          ServiceOrderStatus.AWAITING_PAYMENT,
          ServiceOrderStatus.AWAITING_LAB_CONFIRMATION,
          ServiceOrderStatus.AWAITING_FILM,
          ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT,
          ServiceOrderStatus.IN_PROCESSING,
          ServiceOrderStatus.AWAITING_TOP_UP,
          ServiceOrderStatus.READY_FOR_HANDOVER,
          ServiceOrderStatus.DELIVERED);

  private static final Set<ServiceOrderStatus> SUSPENDED_ONLY =
      Set.of(ServiceOrderStatus.SUSPENDED);

  private final ServiceOrderRepository serviceOrderRepository;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final UserAccountService userAccountService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final OrderShipmentStatusReader orderShipmentStatusReader;

  /**
   * BR-36: khoá tài khoản → mọi đơn đang mở ({@link #SUSPENDABLE_STATUSES}) của tài khoản chuyển
   * {@code SUSPENDED}, lưu {@code status_before_suspension}. Khoá dòng ({@code SELECT ... FOR
   * UPDATE}); đơn đã {@code SUSPENDED} hoặc đã kết thúc thì bỏ qua (idempotent). Audit {@code
   * ORDER_SUSPENDED}; báo bên còn lại của đơn.
   */
  @EventListener
  @Transactional
  public void onAccountLocked(AccountLockedEvent event) {
    Long accountId = event.accountId();
    int suspended = 0;
    for (Long orderId : orderIdsOf(accountId, SUSPENDABLE_STATUSES)) {
      ServiceOrder order = serviceOrderRepository.findByIdForUpdate(orderId).orElse(null);
      if (order == null || !SUSPENDABLE_STATUSES.contains(order.getStatus())) {
        continue;
      }
      ServiceOrderStatus before = order.getStatus();
      order.setStatusBeforeSuspension(before);
      order.setStatus(ServiceOrderStatus.SUSPENDED);
      order = serviceOrderRepository.saveAndFlush(order);

      Map<String, Object> after = new LinkedHashMap<>();
      after.put("status", ServiceOrderStatus.SUSPENDED.name());
      after.put("statusBeforeSuspension", before.name());
      after.put("accountId", accountId);
      after.put("actorAccountId", event.actorAccountId());
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.ORDER_SUSPENDED,
              AuditTargetType.SERVICE_ORDER,
              order.getId(),
              "BR-36: tài khoản #" + accountId + " bị khoá",
              Map.of("status", before.name()),
              after));

      OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
      Long otherParty =
          accountId.equals(order.getPhotographerAccountId())
              ? lab.ownerAccountId()
              : order.getPhotographerAccountId();
      eventPublisher.publishEvent(
          new NotificationEvent(
              otherParty,
              NotificationType.ORDER_STATUS,
              "Đơn " + order.getOrderCode() + " tạm ngưng",
              "Đơn "
                  + order.getOrderCode()
                  + " tạm ngưng do tài khoản liên quan bị khoá. Admin sẽ xử lý.",
              null));
      suspended++;
    }
    log.info("AccountLockedEvent for account {}: {} order(s) suspended", accountId, suspended);
  }

  /**
   * BR-36: mở khoá tài khoản → đơn {@code SUSPENDED} của tài khoản quay về {@code
   * status_before_suspension} nếu bên còn lại của đơn không bị khoá ({@code LOCKED}); bên còn lại
   * vẫn bị khoá thì giữ {@code SUSPENDED}. Audit {@code ORDER_RESUMED}; báo hai bên.
   */
  @EventListener
  @Transactional
  public void onAccountUnlocked(AccountUnlockedEvent event) {
    Long accountId = event.accountId();
    int resumed = 0;
    for (Long orderId : orderIdsOf(accountId, SUSPENDED_ONLY)) {
      ServiceOrder order = serviceOrderRepository.findByIdForUpdate(orderId).orElse(null);
      if (order == null
          || order.getStatus() != ServiceOrderStatus.SUSPENDED
          || order.getStatusBeforeSuspension() == null) {
        continue;
      }
      OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
      Long otherParty =
          accountId.equals(order.getPhotographerAccountId())
              ? lab.ownerAccountId()
              : order.getPhotographerAccountId();
      if (isLocked(otherParty)) {
        log.info(
            "Service order {} stays SUSPENDED: other party {} is still locked",
            order.getId(),
            otherParty);
        continue;
      }
      if (orderShipmentStatusReader.hasLostShipment(order.getId())) {
        log.info(
            "Service order {} stays SUSPENDED: shipment is currently LOST",
            order.getId());
        continue;
      }
      ServiceOrderStatus restored = order.getStatusBeforeSuspension();
      order.setStatus(restored);
      order.setStatusBeforeSuspension(null);
      order = serviceOrderRepository.saveAndFlush(order);

      Map<String, Object> after = new LinkedHashMap<>();
      after.put("status", restored.name());
      after.put("accountId", accountId);
      after.put("actorAccountId", event.actorAccountId());
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.ORDER_RESUMED,
              AuditTargetType.SERVICE_ORDER,
              order.getId(),
              "BR-36: tài khoản #" + accountId + " được mở khoá",
              Map.of("status", ServiceOrderStatus.SUSPENDED.name()),
              after));

      String title = "Đơn " + order.getOrderCode() + " tiếp tục xử lý";
      String body =
          "Tài khoản liên quan đã được mở khoá. Đơn "
              + order.getOrderCode()
              + " tiếp tục ở trạng thái "
              + restored.name()
              + ".";
      for (Long recipient : List.of(order.getPhotographerAccountId(), lab.ownerAccountId())) {
        eventPublisher.publishEvent(
            new NotificationEvent(recipient, NotificationType.ORDER_STATUS, title, body, null));
      }
      resumed++;
    }
    log.info("AccountUnlockedEvent for account {}: {} order(s) resumed", accountId, resumed);
  }

  /** Id đơn mà tài khoản là Photographer, cộng đơn của lab nếu tài khoản là chủ lab. */
  private List<Long> orderIdsOf(Long accountId, Set<ServiceOrderStatus> statuses) {
    List<Long> ids =
        new ArrayList<>(
            serviceOrderRepository.findIdsByPhotographerAccountIdAndStatusIn(accountId, statuses));
    UserAccountResponse account = userAccountService.getCurrentAccount(accountId);
    if (account.role() == UserAccountRole.FILM_LAB_OWNER) {
      Long labId = labAccessService.requireOwnedLab(accountId).getId();
      ids.addAll(serviceOrderRepository.findIdsByFilmLabIdAndStatusIn(labId, statuses));
    }
    return ids;
  }

  private boolean isLocked(Long accountId) {
    return userAccountService.getCurrentAccount(accountId).status() == UserAccountStatus.LOCKED;
  }
}
