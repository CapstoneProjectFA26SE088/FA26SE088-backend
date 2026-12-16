package com.fa26se088.filmlink.dto.account.response;

import java.time.Instant;

/**
 * UC10: người nộp hồ sơ Expert, chỉ Admin thấy.
 *
 * @param accountCreatedAt ngày tạo tài khoản
 * @param closedOrderCount số Service Order đã {@code CLOSED}
 */
public record ExpertApplicantResponse(
    Long accountId,
    String displayName,
    String email,
    Instant accountCreatedAt,
    long closedOrderCount) {}
