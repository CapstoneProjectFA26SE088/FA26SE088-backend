package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import java.math.BigDecimal;
import java.time.Instant;

/** Thông tin quy tắc tỷ lệ hoa hồng riêng theo Film Lab hoặc Service Package (UC54, BR-10). */
public record CommissionRateRuleResponse(
    Long id,
    CommissionRateRuleTargetType targetType,
    Long filmLabId,
    String labName,
    Long servicePackageId,
    String servicePackageName,
    BigDecimal ratePercent,
    String note,
    Long createdByAccountId,
    Instant createdAt,
    Instant updatedAt) {}
