package com.fa26se088.filmlink.dto.payment.request;

import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import java.time.LocalDate;

/** Bộ lọc hàng đợi kỳ nợ hoa hồng toàn hệ thống dành cho Admin (UC32, UC33, UC34). */
public record AdminCommissionDebtFilter(
    CommissionDebtStatus status,
    Boolean overdueOnly,
    Boolean hasPendingReport,
    LocalDate billingPeriod,
    Long filmLabId) {}
