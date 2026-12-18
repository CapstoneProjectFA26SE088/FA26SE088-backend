package com.fa26se088.filmlink.dto.payment.request;

import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import java.time.Instant;

/** Bộ lọc sổ cái hoa hồng toàn hệ thống dành cho Admin (UC32, BR-10, BR-55). */
public record AdminCommissionFilter(
    CommissionKind kind,
    CommissionCollectionMode collectionMode,
    CommissionStatus status,
    Long filmLabId,
    Long commissionDebtId,
    Instant from,
    Instant to) {}
