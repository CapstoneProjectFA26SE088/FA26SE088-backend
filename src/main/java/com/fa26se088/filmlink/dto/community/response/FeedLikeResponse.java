package com.fa26se088.filmlink.dto.community.response;

/** Kết quả thích / bỏ thích một bài. */
public record FeedLikeResponse(long likeCount, boolean likedByMe) {}
