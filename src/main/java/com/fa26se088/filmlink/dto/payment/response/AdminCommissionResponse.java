package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import java.math.BigDecimal;
import java.time.Instant;

/** Một dòng trên sổ cái hoa hồng toàn hệ thống của Admin kèm tên Lab và mã đơn/ký gửi. */
public record AdminCommissionResponse(
    Long id,
    CommissionKind kind,
    Long filmLabId,
    String labName,
    Long serviceOrderId,
    String orderCode,
    Long consignmentSaleId,
    String saleCode,
    Long complaintId,
    Long baseAmountVnd,
    BigDecimal ratePercent,
    Long amountVnd,
    CommissionCollectionMode collectionMode,
    CommissionStatus status,
    Long commissionDebtId,
    Instant eligibleAt,
    String waiverReason,
    Instant createdAt,
    Instant updatedAt) {}
