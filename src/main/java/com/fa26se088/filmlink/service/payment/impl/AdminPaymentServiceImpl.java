package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminPaymentFilter;
import com.fa26se088.filmlink.dto.payment.response.AdminPaymentResponse;
import com.fa26se088.filmlink.dto.payment.response.PaymentGatewayEventResponse;
import com.fa26se088.filmlink.dto.payment.response.RecipientBankSnapshotResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.PaymentGatewayEvent;
import com.fa26se088.filmlink.entity.payment.PayoutAccount;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.PaymentMapper;
import com.fa26se088.filmlink.repository.payment.PaymentGatewayEventRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.repository.payment.PayoutAccountRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.AdminPaymentService;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.AccountLabel;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.OrderRef;
import com.fa26se088.filmlink.service.payment.impl.PaymentReferenceLabelReader.SaleRef;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Thực thi sổ cái thanh toán toàn sàn và xử lý hoàn tiền thủ công cho Admin (SCR-58, UH-24). */
@Service
@RequiredArgsConstructor
public class AdminPaymentServiceImpl implements AdminPaymentService {

  private final PaymentRepository paymentRepository;
  private final PaymentGatewayEventRepository gatewayEventRepository;
  private final PayoutAccountRepository payoutAccountRepository;
  private final PaymentMapper paymentMapper;
  private final PaymentReferenceLabelReader labelReader;
  private final StorageClient storageClient;
  private final AuditLogService auditLogService;
  private final NotificationService notificationService;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminPaymentResponse> searchPayments(
      AdminPaymentFilter filter, Pageable pageable, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    Page<Payment> page = paymentRepository.findAll(PaymentRepository.byFilter(filter), pageable);
    if (page.isEmpty()) {
      return PageResponse.from(page, p -> null);
    }
    Map<Long, AdminPaymentResponse> enrichedById =
        enrichBatch(page.getContent()).stream()
            .collect(Collectors.toMap(AdminPaymentResponse::id, r -> r));
    return PageResponse.from(page, p -> enrichedById.get(p.getId()));
  }

  /**
   * UH-24, SCR-58: hoàn tất hoàn tiền thủ công cho giao dịch chiều OUT đang {@code
   * AWAITING_MANUAL}. Ghi {@code method = BANK_TRANSFER}, {@code receiptBlobKey}, {@code
   * recordedByAccountId = admin.id()} khớp ràng buộc {@code ck_payments_receipt} và {@code
   * ck_payments_recorder}.
   */
  @Override
  @Transactional
  public AdminPaymentResponse completeManualRefund(
      Long paymentId, MultipartFile receipt, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    if (receipt == null || receipt.isEmpty()) {
      throw new BusinessException(
          ErrorCode.PAYMENT_RECEIPT_REQUIRED, "Cần đính kèm biên lai chuyển khoản hoàn tiền.");
    }
    Payment payment =
        paymentRepository
            .findByIdForUpdate(paymentId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.PAYMENT_NOT_FOUND,
                        "Không tìm thấy giao dịch với ID: " + paymentId));
    if (payment.getDirection() != PaymentDirection.OUT
        || payment.getStatus() != PaymentStatus.AWAITING_MANUAL) {
      throw new BusinessException(
          ErrorCode.PAYMENT_INVALID_STATE,
          "Chỉ xử lý hoàn tiền thủ công cho giao dịch hoàn tiền đang ở trạng thái AWAITING_MANUAL.");
    }

    String blobKey = uploadRefundReceipt(receipt);
    Instant now = clock.instant();
    PaymentMethod previousMethod = payment.getMethod();

    payment.setMethod(PaymentMethod.BANK_TRANSFER);
    payment.setReceiptBlobKey(blobKey);
    payment.setRecordedByAccountId(adminAccount.id());
    payment.setStatus(PaymentStatus.SUCCEEDED);
    payment.setSucceededAt(now);
    payment.setFailureReason(null);
    payment.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    Payment saved = paymentRepository.save(payment);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.PAYMENT_MANUAL_REFUND_COMPLETED,
            AuditTargetType.PAYMENT,
            saved.getId(),
            "Admin #"
                + adminAccount.id()
                + " xác nhận hoàn tiền thủ công "
                + saved.getAmountVnd()
                + " VND cho giao dịch "
                + saved.getTransactionCode(),
            Map.of(
                "status",
                PaymentStatus.AWAITING_MANUAL.name(),
                "method",
                previousMethod.name()),
            Map.of(
                "status",
                saved.getStatus().name(),
                "method",
                saved.getMethod().name(),
                "amountVnd",
                saved.getAmountVnd(),
                "succeededAt",
                now.toString())));

    notificationService.notify(
        saved.getCounterpartyAccountId(),
        NotificationType.PAYMENT,
        "Đã hoàn tiền " + saved.getTransactionCode(),
        "Nền tảng đã hoàn trả "
            + saved.getAmountVnd()
            + " VND qua chuyển khoản ngân hàng cho giao dịch "
            + saved.getTransactionCode()
            + ".",
        null);

    return enrichBatch(List.of(saved)).get(0);
  }

  @Override
  @Transactional(readOnly = true)
  public List<PaymentGatewayEventResponse> getGatewayEvents(
      Long paymentId, AuthenticatedAccount adminAccount) {
    requireAdmin(adminAccount);
    if (!paymentRepository.existsById(paymentId)) {
      throw new BusinessException(
          ErrorCode.PAYMENT_NOT_FOUND, "Không tìm thấy giao dịch với ID: " + paymentId);
    }
    return gatewayEventRepository.findByPaymentIdOrderByReceivedAtDesc(paymentId).stream()
        .map(AdminPaymentServiceImpl::toGatewayEventResponse)
        .toList();
  }

  private List<AdminPaymentResponse> enrichBatch(List<Payment> payments) {
    Set<Long> accountIds = new HashSet<>();
    Set<Long> refundRecipientIds = new HashSet<>();
    Set<Long> orderIds = new HashSet<>();
    Set<Long> saleIds = new HashSet<>();

    for (Payment p : payments) {
      if (p.getCounterpartyAccountId() != null) {
        accountIds.add(p.getCounterpartyAccountId());
        if (p.getDirection() == PaymentDirection.OUT) {
          refundRecipientIds.add(p.getCounterpartyAccountId());
        }
      }
      if (p.getServiceOrderId() != null) {
        orderIds.add(p.getServiceOrderId());
      }
      if (p.getConsignmentSaleId() != null) {
        saleIds.add(p.getConsignmentSaleId());
      }
    }

    Map<Long, AccountLabel> accounts = labelReader.findAccountLabels(accountIds);
    Map<Long, OrderRef> orders = labelReader.findOrderRefs(orderIds);
    Map<Long, SaleRef> sales = labelReader.findSaleRefs(saleIds);
    Map<Long, PayoutAccount> bankAccounts =
        refundRecipientIds.isEmpty()
            ? Map.of()
            : payoutAccountRepository.findByUserAccountIdIn(refundRecipientIds).stream()
                .collect(Collectors.toMap(PayoutAccount::getUserAccountId, pa -> pa));

    List<AdminPaymentResponse> result = new ArrayList<>(payments.size());
    for (Payment p : payments) {
      AccountLabel acc =
          p.getCounterpartyAccountId() != null ? accounts.get(p.getCounterpartyAccountId()) : null;
      OrderRef order =
          p.getServiceOrderId() != null ? orders.get(p.getServiceOrderId()) : null;
      SaleRef sale =
          p.getConsignmentSaleId() != null ? sales.get(p.getConsignmentSaleId()) : null;
      PayoutAccount pa =
          p.getDirection() == PaymentDirection.OUT && p.getCounterpartyAccountId() != null
              ? bankAccounts.get(p.getCounterpartyAccountId())
              : null;
      RecipientBankSnapshotResponse bankSnapshot =
          pa == null
              ? null
              : new RecipientBankSnapshotResponse(
                  pa.getBankName(), pa.getBankAccountNumber(), pa.getAccountHolderName());

      result.add(
          new AdminPaymentResponse(
              p.getId(),
              p.getTransactionCode(),
              p.getPurpose(),
              p.getDirection(),
              p.getMethod(),
              p.getStatus(),
              p.getAmountVnd(),
              p.getServiceOrderId(),
              order != null ? order.orderCode() : null,
              p.getConsignmentSaleId(),
              sale != null ? sale.saleCode() : null,
              p.getCommissionDebtId(),
              p.getRefundedPaymentId(),
              p.getCounterpartyAccountId(),
              acc != null ? acc.email() : null,
              acc != null ? acc.fullName() : null,
              bankSnapshot,
              p.getRecordedByAccountId(),
              p.getReceiptBlobKey(),
              paymentMapper.resolveSignedUrl(p.getReceiptBlobKey()),
              p.getPaymentUrlExpiresAt(),
              p.getGatewayTransactionNo(),
              p.getGatewayResponseCode(),
              p.getGatewayBankCode(),
              p.getConfirmationStatus(),
              p.getConfirmedAt(),
              p.getSucceededAt(),
              p.getFailureReason(),
              p.getCreatedAt(),
              p.getUpdatedAt()));
    }
    return result;
  }

  private String uploadRefundReceipt(MultipartFile receipt) {
    try (InputStream in = receipt.getInputStream()) {
      return storageClient.upload(
          StoragePurpose.REFUND_RECEIPT, receipt.getOriginalFilename(), in, receipt.getSize());
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file biên lai hoàn tiền.");
    }
  }

  private static PaymentGatewayEventResponse toGatewayEventResponse(PaymentGatewayEvent e) {
    return new PaymentGatewayEventResponse(
        e.getId(),
        e.getProvider(),
        e.getEventType(),
        e.getTransactionCode(),
        e.getPaymentId(),
        e.getGatewayTransactionNo(),
        e.getResponseCode(),
        e.getAmountVnd(),
        e.isSignatureValid(),
        e.getRawPayload(),
        e.getReceivedAt());
  }

  private static void requireAdmin(AuthenticatedAccount account) {
    if (account == null || account.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Chỉ Quản trị viên mới được thực hiện thao tác này.");
    }
  }
}
