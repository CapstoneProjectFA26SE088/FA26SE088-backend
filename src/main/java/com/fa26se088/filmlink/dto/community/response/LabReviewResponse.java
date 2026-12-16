package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * Đánh giá lab (UC37) kèm câu trả lời của lab (UC38).
 *
 * <p>API công khai không có {@code serviceOrderId} và {@code orderCode} (NFR-PRI-04); người viết và
 * chủ lab thì có.
 *
 * @param editableUntil hạn người viết còn sửa được ({@code LAB_REVIEW_EDIT_DAYS})
 */
public record LabReviewResponse(
    Long id,
    @JsonInclude(JsonInclude.Include.NON_NULL) Long serviceOrderId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String orderCode,
    Long filmLabId,
    String labName,
    int rating,
    String content,
    List<CommunityPhotoResponse> photos,
    ContentStatus status,
    LabReviewAuthorResponse author,
    String labReply,
    Instant labRepliedAt,
    Instant createdAt,
    Instant updatedAt,
    Instant editableUntil) {}
