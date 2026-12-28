package com.fa26se088.filmlink.dto.moderation.response;

import java.time.Instant;

/** Một dòng giải trình bổ sung trong khiếu nại (UC51, UC52). */
public record ComplaintStatementResponse(
    Long id, Long authorAccountId, String content, Instant createdAt) {}
