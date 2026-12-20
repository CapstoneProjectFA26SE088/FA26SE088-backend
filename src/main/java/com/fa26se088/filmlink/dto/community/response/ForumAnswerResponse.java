package com.fa26se088.filmlink.dto.community.response;

import java.time.Instant;

/**
 * Câu trả lời của thread (UC41).
 *
 * @param accepted câu trả lời hay nhất của thread
 * @param editable người gọi là người viết và thread chưa khoá
 * @param deletable người gọi là người viết
 */
public record ForumAnswerResponse(
    Long id,
    ForumAuthorResponse author,
    String content,
    boolean accepted,
    Instant createdAt,
    Instant updatedAt,
    boolean editable,
    boolean deletable) {}
