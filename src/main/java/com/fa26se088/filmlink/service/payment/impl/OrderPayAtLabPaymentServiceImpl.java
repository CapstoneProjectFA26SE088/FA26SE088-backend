package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import com.fa26se088.filmlink.service.payment.event.PayAtLabCollectionDisputedEvent;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Triển khai UC31, BR-24, UH-22 cho bản ghi thu tiền tại lab của Service Order. */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderPayAtLabPaymentServiceImpl implements OrderPayAtLabPaymentService {

  private static final String TXN_REF_ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final int TXN_REF_LENGTH = 12;
  private static final int MAX_RECORDS_PER_ORDER = 2;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final PaymentRepository paymentRepository;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final PayAtLabAlertAuditReader alertAuditReader;
  private final PlatformTransactionManager transactionManager;
  private final Clock clock;

  @Override
  @Transactional
  public PayAtLabCollectionResponse recordOrderCollection(
      Long serviceOrderId,
      Long photographerAccountId,
      Long labOwnerAccountId,
      long amountVnd,
      Instant collectedAt,
      String note) {
    List<Payment> existing =
        paymentRepository.findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
            serviceOrderId, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT);

    if (existing.size() >= MAX_RECORDS_PER_ORDER) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_ALREADY_RECORDED,
          "Đơn dịch vụ đã đạt giới hạn tối đa số lần ghi nhận thu tiền tại lab.");
    }
    if (!existing.isEmpty()
        && existing.getFirst().getConfirmationStatus() != PaymentConfirmationStatus.DISPUTED) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_ALREADY_RECORDED,
          "Đơn dịch vụ đã có bản ghi thu tiền tại lab đang chờ xác nhận hoặc đã xác nhận.");
    }

    Instant now = clock.instant();
    int confirmDays = systemParameterService.getInteger(SystemParameterKey.PAY_AT_LAB_CONFIRM_DAYS);
    Instant effectiveCollectedAt = collectedAt != null ? collectedAt : now;
    Instant dueAt = now.plus(Duration.ofDays(confirmDays));

    Payment payment = new Payment();
    payment.setTransactionCode("PL" + generateTxnRef());
    payment.setPurpose(PaymentPurpose.ORDER_PAYMENT);
    payment.setDirection(PaymentDirection.IN);
    payment.setMethod(PaymentMethod.PAY_AT_LAB);
    payment.setStatus(PaymentStatus.SUCCEEDED);
    payment.setAmountVnd(amountVnd);
    payment.setServiceOrderId(serviceOrderId);
    payment.setCounterpartyAccountId(photographerAccountId);
    payment.setRecordedByAccountId(labOwnerAccountId);
    payment.setConfirmationStatus(PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    payment.setConfirmationDueAt(dueAt);
    payment.setConfirmationReminderCount((short) 0);
    payment.setSucceededAt(effectiveCollectedAt);

    Payment saved = paymentRepository.saveAndFlush(payment);

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("serviceOrderId", serviceOrderId);
    after.put("amountVnd", amountVnd);
    after.put("collectedAt", effectiveCollectedAt.toString());
    after.put("confirmationStatus", PaymentConfirmationStatus.AWAITING_CONFIRMATION.name());
    after.put("confirmationDueAt", dueAt.toString());
    if (note != null && !note.isBlank()) {
      after.put("note", note.trim());
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAY_AT_LAB_COLLECTION_RECORDED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Lab ghi nhận thu tại quầy " + amountVnd + " VND cho đơn #" + serviceOrderId,
            null,
            after));

    return toResponse(saved);
  }

  @Override
  @Transactional
  public PayAtLabCollectionResponse confirmOrderCollection(
      Long serviceOrderId, Long photographerAccountId) {
    Payment payment = requireLatestAwaitingForUpdate(serviceOrderId);

    Instant now = clock.instant();
    payment.setConfirmationStatus(PaymentConfirmationStatus.CONFIRMED);
    payment.setConfirmedAt(now);
    Payment saved = paymentRepository.saveAndFlush(payment);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAY_AT_LAB_COLLECTION_CONFIRMED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Photographer xác nhận đã thanh toán tại lab cho đơn #" + serviceOrderId,
            Map.of("confirmationStatus", PaymentConfirmationStatus.AWAITING_CONFIRMATION.name()),
            Map.of(
                "confirmationStatus", PaymentConfirmationStatus.CONFIRMED.name(),
                "confirmedAt", now.toString(),
                "serviceOrderId", serviceOrderId)));

    return toResponse(saved);
  }

  @Override
  @Transactional
  public PayAtLabCollectionResponse disputeOrderCollection(
      Long serviceOrderId, Long photographerAccountId, String reason) {
    Payment payment = requireLatestAwaitingForUpdate(serviceOrderId);
    String trimmedReason = reason.trim();

    Instant now = clock.instant();
    payment.setConfirmationStatus(PaymentConfirmationStatus.DISPUTED);
    Payment saved = paymentRepository.saveAndFlush(payment);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAY_AT_LAB_COLLECTION_DISPUTED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Photographer phản đối bản ghi thu tiền tại lab của đơn #" + serviceOrderId,
            Map.of("confirmationStatus", PaymentConfirmationStatus.AWAITING_CONFIRMATION.name()),
            Map.of(
                "confirmationStatus", PaymentConfirmationStatus.DISPUTED.name(),
                "serviceOrderId", serviceOrderId,
                "reason", trimmedReason)));

    eventPublisher.publishEvent(
        new PayAtLabCollectionDisputedEvent(
            saved.getId(), serviceOrderId, photographerAccountId, trimmedReason, now));

    return toResponse(saved);
  }

  @Override
  @Transactional(readOnly = true)
  public PayAtLabCollectionResponse getLatestCollection(Long serviceOrderId) {
    return paymentRepository
        .findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
            serviceOrderId, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT)
        .stream()
        .findFirst()
        .map(OrderPayAtLabPaymentServiceImpl::toResponse)
        .orElse(null);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean hasConfirmedCollection(Long serviceOrderId) {
    return paymentRepository
        .existsByServiceOrderIdAndMethodAndPurposeAndStatusAndConfirmationStatus(
            serviceOrderId,
            PaymentMethod.PAY_AT_LAB,
            PaymentPurpose.ORDER_PAYMENT,
            PaymentStatus.SUCCEEDED,
            PaymentConfirmationStatus.CONFIRMED);
  }

  @Override
  public int processConfirmationReminders() {
    List<Long> paymentIds =
        paymentRepository.findIdsByPayAtLabAwaitingConfirmation(
            PaymentMethod.PAY_AT_LAB,
            PaymentPurpose.ORDER_PAYMENT,
            PaymentStatus.SUCCEEDED,
            PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    if (paymentIds.isEmpty()) {
      return 0;
    }

    TransactionTemplate perPayment = new TransactionTemplate(transactionManager);
    perPayment.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int processed = 0;
    for (Long paymentId : paymentIds) {
      try {
        if (Boolean.TRUE.equals(perPayment.execute(status -> processSingleReminder(paymentId)))) {
          processed++;
        }
      } catch (RuntimeException ex) {
        log.warn("[PayAtLabConfirmationJob] Lỗi xử lý payment {}: {}", paymentId, ex.toString());
      }
    }
    return processed;
  }

  private boolean processSingleReminder(Long paymentId) {
    Payment payment = paymentRepository.findByIdForUpdate(paymentId).orElse(null);
    if (payment == null
        || payment.getStatus() != PaymentStatus.SUCCEEDED
        || payment.getConfirmationStatus() != PaymentConfirmationStatus.AWAITING_CONFIRMATION) {
      return false;
    }

    Instant now = clock.instant();
    if (payment.getConfirmationDueAt() != null && now.isAfter(payment.getConfirmationDueAt())) {
      if (alertAuditReader.hasAdminAlerted(paymentId)) {
        return false;
      }
      for (Long adminId : alertAuditReader.findActiveAdminAccountIds()) {
        eventPublisher.publishEvent(
            new NotificationEvent(
                adminId,
                NotificationType.PAYMENT,
                "Quá hạn xác nhận thu tiền tại lab",
                "Bản ghi thu tiền tại lab #"
                    + payment.getTransactionCode()
                    + " của đơn #"
                    + payment.getServiceOrderId()
                    + " đã quá hạn xác nhận và cần Admin kiểm tra.",
                "/admin/orders/" + payment.getServiceOrderId()));
      }
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.PAY_AT_LAB_ADMIN_ALERTED,
              AuditTargetType.PAYMENT,
              paymentId,
              "System cảnh báo Admin bản ghi PAY_AT_LAB quá hạn xác nhận cho đơn #"
                  + payment.getServiceOrderId(),
              null,
              Map.of(
                  "serviceOrderId", payment.getServiceOrderId(),
                  "confirmationDueAt", payment.getConfirmationDueAt().toString())));
      return true;
    }

    Instant anchor =
        payment.getSucceededAt() != null ? payment.getSucceededAt() : payment.getCreatedAt();
    long elapsedDays = Duration.between(anchor, now).toDays();
    short targetCount;
    if (elapsedDays >= 6) {
      targetCount = 3;
    } else if (elapsedDays >= 3) {
      targetCount = 2;
    } else if (elapsedDays >= 1) {
      targetCount = 1;
    } else {
      return false;
    }

    short currentCount =
        payment.getConfirmationReminderCount() != null ? payment.getConfirmationReminderCount() : 0;
    if (targetCount <= currentCount) {
      return false;
    }

    payment.setConfirmationReminderCount(targetCount);
    paymentRepository.saveAndFlush(payment);

    eventPublisher.publishEvent(
        new NotificationEvent(
            payment.getCounterpartyAccountId(),
            NotificationType.PAYMENT,
            "Nhắc xác nhận thanh toán tại lab (lần " + targetCount + ")",
            "Lab đã ghi nhận thu "
                + payment.getAmountVnd()
                + " VND tại quầy cho đơn #"
                + payment.getServiceOrderId()
                + ". Vui lòng xác nhận hoặc phản đối trước hạn.",
            "/orders/" + payment.getServiceOrderId()));
    return true;
  }

  private Payment requireLatestAwaitingForUpdate(Long serviceOrderId) {
    Payment latest =
        paymentRepository
            .findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
                serviceOrderId, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT)
            .stream()
            .findFirst()
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
                        "Đơn dịch vụ chưa có bản ghi thu tiền tại lab để xác nhận hoặc phản đối."));

    Payment locked =
        paymentRepository
            .findByIdForUpdate(latest.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
                        "Không tìm thấy bản ghi thu tiền tại lab."));

    if (locked.getConfirmationStatus() != PaymentConfirmationStatus.AWAITING_CONFIRMATION) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
          "Bản ghi thu tiền tại lab hiện không ở trạng thái chờ xác nhận.");
    }
    return locked;
  }

  private static PayAtLabCollectionResponse toResponse(Payment payment) {
    return new PayAtLabCollectionResponse(
        payment.getId(),
        payment.getAmountVnd(),
        payment.getSucceededAt(),
        payment.getConfirmationStatus(),
        payment.getConfirmationDueAt(),
        payment.getConfirmedAt());
  }

  private static String generateTxnRef() {
    StringBuilder sb = new StringBuilder(TXN_REF_LENGTH);
    for (int i = 0; i < TXN_REF_LENGTH; i++) {
      sb.append(TXN_REF_ALPHABET.charAt(SECURE_RANDOM.nextInt(TXN_REF_ALPHABET.length())));
    }
    return sb.toString();
  }
}
