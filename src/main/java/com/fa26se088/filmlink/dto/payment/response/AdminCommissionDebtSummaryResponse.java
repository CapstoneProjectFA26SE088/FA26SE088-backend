package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import java.time.Instant;
import java.time.LocalDate;

/** Một dòng tóm tắt trên hàng đợi công nợ hoa hồng toàn sàn của Admin (UC32, UC33, UC34). */
public record AdminCommissionDebtSummaryResponse(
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
    int pendingReportCount,
    Short activeSanctionLevel,
    Instant settledAt,
    Long settledByAccountId,
    Instant createdAt,
    Instant updatedAt) {}
