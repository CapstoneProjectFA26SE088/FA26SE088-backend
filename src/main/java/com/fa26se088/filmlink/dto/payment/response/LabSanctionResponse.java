package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.SanctionLiftReason;
import java.time.Instant;
import java.time.LocalDate;

/** Thông tin mức chế tài nợ hoa hồng quá hạn của một Film Lab (UC34, BR-21). */
public record LabSanctionResponse(
    Long id,
    Long filmLabId,
    String labName,
    Long commissionDebtId,
    LocalDate billingPeriod,
    int daysOverdue,
    Short sanctionLevel,
    Instant appliedAt,
    Instant liftedAt,
    SanctionLiftReason liftReason) {}
