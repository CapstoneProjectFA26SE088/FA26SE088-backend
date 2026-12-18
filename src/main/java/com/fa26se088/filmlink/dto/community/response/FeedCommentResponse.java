package com.fa26se088.filmlink.dto.community.response;

import java.time.Instant;

/** Bình luận của bài feed; {@code deletable} = người gọi là người viết. */
public record FeedCommentResponse(
    Long id, FeedAuthorResponse author, String content, Instant createdAt, boolean deletable) {}
