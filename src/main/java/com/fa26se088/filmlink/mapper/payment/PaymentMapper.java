package com.fa26se088.filmlink.mapper.payment;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.payment.response.PaymentResponse;
import com.fa26se088.filmlink.entity.payment.Payment;
import java.net.URI;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Chuyển đổi {@link Payment} sang {@link PaymentResponse}. Viết tay, không dùng MapStruct. */
@Component
public class PaymentMapper {

  private final StorageClient storageClient;

  @Autowired
  public PaymentMapper(StorageClient storageClient) {
    this.storageClient = storageClient;
  }

  /** Constructor tương thích ngược cho unit test không truyền {@link StorageClient}. */
  public PaymentMapper() {
    this(null);
  }

  public PaymentResponse toResponse(Payment payment) {
    return toResponse(payment, null);
  }

  public PaymentResponse toResponse(Payment payment, String paymentUrl) {
    if (payment == null) {
      return null;
    }
    String receiptUrl = resolveSignedUrl(payment.getReceiptBlobKey());
    return PaymentResponse.builder()
        .id(payment.getId())
        .transactionCode(payment.getTransactionCode())
        .purpose(payment.getPurpose())
        .direction(payment.getDirection())
        .method(payment.getMethod())
        .status(payment.getStatus())
        .amountVnd(payment.getAmountVnd())
        .serviceOrderId(payment.getServiceOrderId())
        .consignmentSaleId(payment.getConsignmentSaleId())
        .commissionDebtId(payment.getCommissionDebtId())
        .refundedPaymentId(payment.getRefundedPaymentId())
        .counterpartyAccountId(payment.getCounterpartyAccountId())
        .recordedByAccountId(payment.getRecordedByAccountId())
        .receiptBlobKey(payment.getReceiptBlobKey())
        .receiptUrl(receiptUrl)
        .paymentUrl(paymentUrl)
        .paymentUrlExpiresAt(payment.getPaymentUrlExpiresAt())
        .gatewayTransactionNo(payment.getGatewayTransactionNo())
        .gatewayResponseCode(payment.getGatewayResponseCode())
        .gatewayBankCode(payment.getGatewayBankCode())
        .confirmationStatus(payment.getConfirmationStatus())
        .confirmedAt(payment.getConfirmedAt())
        .succeededAt(payment.getSucceededAt())
        .failureReason(payment.getFailureReason())
        .createdAt(payment.getCreatedAt())
        .updatedAt(payment.getUpdatedAt())
        .build();
  }

  public String resolveSignedUrl(String blobKey) {
    if (storageClient == null || blobKey == null || blobKey.isBlank()) {
      return null;
    }
    URI signed = storageClient.signedUrl(blobKey);
    return signed != null ? signed.toString() : null;
  }
}
