package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Hồ sơ chi tiết một kỳ nợ hoa hồng cho Admin đối soát: bảng kê đơn, biên lai nộp nợ, nhắc nợ và chế tài. */
public record AdminCommissionDebtDetailResponse(
    Long id,
    Long filmLabId,
    String labName,
    LocalDate billingPeriod,
    LocalDate dueDate,
    Long totalAmountVnd,
    Long paidAmountVnd,
    CommissionDebtStatus status,
    boolean overdue,
    int daysOverdue,
    Instant settledAt,
    Long settledByAccountId,
    Instant createdAt,
    Instant updatedAt,
    LabSanctionResponse activeSanction,
    List<DebtCommissionLineResponse> commissions,
    List<DebtPaymentReportResponse> paymentReports,
    List<CommissionDebtReminderResponse> reminders) {

  /** Một dòng hoa hồng đơn COD / Pay-at-Lab nằm trong kỳ nợ. */
  public record DebtCommissionLineResponse(
      Long commissionId,
      CommissionKind kind,
      Long serviceOrderId,
      String orderCode,
      Long baseAmountVnd,
      BigDecimal ratePercent,
      Long amountVnd,
      Instant eligibleAt) {}

  /** Một lượt báo nộp nợ kèm link biên lai có chữ ký hạn 15 phút (UC33). */
  public record DebtPaymentReportResponse(
      Long paymentId,
      String transactionCode,
      Long amountVnd,
      PaymentStatus status,
      String receiptBlobKey,
      String receiptUrl,
      Long recordedByAccountId,
      String recordedByEmail,
      Instant createdAt,
      Instant succeededAt) {}
}
