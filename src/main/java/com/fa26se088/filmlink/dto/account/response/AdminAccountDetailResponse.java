package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import java.net.URI;
import java.time.Instant;

/** Thông tin chi tiết tài khoản cho Admin (UC11, BR-36). */
public record AdminAccountDetailResponse(
    Long id,
    String email,
    String fullName,
    String phoneNumber,
    URI avatarUrl,
    UserAccountRole role,
    UserAccountStatus status,
    String lockReason,
    Instant lockedAt,
    Long lockedByAccountId,
    boolean mustChangePassword,
    Instant emailVerifiedAt,
    Instant deletedAt,
    Instant createdAt,
    Instant updatedAt,
    AdminAccountLabSummaryResponse lab,
    long openOrderCount,
    long outstandingCommissionDebtVnd) {}
