package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.time.Instant;

/** Một dòng giao dịch trên sổ cái thanh toán & hàng đợi hoàn tiền thủ công của Admin (SCR-58). */
public record AdminPaymentResponse(
    Long id,
    String transactionCode,
    PaymentPurpose purpose,
    PaymentDirection direction,
    PaymentMethod method,
    PaymentStatus status,
    Long amountVnd,
    Long serviceOrderId,
    String orderCode,
    Long consignmentSaleId,
    String saleCode,
    Long commissionDebtId,
    Long refundedPaymentId,
    Long counterpartyAccountId,
    String counterpartyEmail,
    String counterpartyFullName,
    RecipientBankSnapshotResponse recipientBankAccount,
    Long recordedByAccountId,
    String receiptBlobKey,
    String receiptUrl,
    Instant paymentUrlExpiresAt,
    String gatewayTransactionNo,
    String gatewayResponseCode,
    String gatewayBankCode,
    PaymentConfirmationStatus confirmationStatus,
    Instant confirmedAt,
    Instant succeededAt,
    String failureReason,
    Instant createdAt,
    Instant updatedAt) {}
