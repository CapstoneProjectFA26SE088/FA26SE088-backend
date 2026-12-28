package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import java.time.Instant;

/** Thông tin tóm tắt tài khoản trong danh sách quản trị của Admin (UC11). */
public record AdminAccountSummaryResponse(
    Long id,
    String email,
    String fullName,
    String phoneNumber,
    UserAccountRole role,
    UserAccountStatus status,
    String labName,
    Instant lockedAt,
    Instant createdAt) {}
