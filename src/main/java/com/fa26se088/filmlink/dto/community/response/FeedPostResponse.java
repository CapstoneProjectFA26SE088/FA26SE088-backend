package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import java.time.Instant;
import java.util.List;

/**
 * Bài Photo Feed (UC39).
 *
 * @param labPost bài PR của lab: tác giả là chủ của {@code lab}
 * @param likedByMe người gọi đã thích; luôn {@code false} khi không có token
 * @param editable người gọi là tác giả
 */
public record FeedPostResponse(
    Long id,
    boolean labPost,
    FeedAuthorResponse author,
    FeedLabResponse lab,
    String caption,
    FeedFilmStockResponse filmStock,
    String filmStockNameText,
    String camera,
    List<CommunityPhotoResponse> images,
    long likeCount,
    long commentCount,
    boolean likedByMe,
    ContentStatus status,
    Instant createdAt,
    Instant updatedAt,
    boolean editable) {}
