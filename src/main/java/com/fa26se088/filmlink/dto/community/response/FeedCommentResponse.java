package com.fa26se088.filmlink.dto.community.response;

import java.time.Instant;

/**
 * Bình luận của bài feed. {@code updatedAt} khác {@code createdAt} khi bình luận đã được sửa.
 *
 * @param editable người gọi là người viết
 * @param deletable người gọi là người viết hoặc chủ bài
 */
public record FeedCommentResponse(
    Long id,
    FeedAuthorResponse author,
    String content,
    Instant createdAt,
    Instant updatedAt,
    boolean editable,
    boolean deletable) {}
