package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import java.time.Instant;

/**
 * Chi tiết thread (UC41): các trường của {@link ForumThreadSummaryResponse} và nội dung đầy đủ.
 *
 * @param acceptedAnswerId null khi chưa chọn, hoặc câu đã chọn đang bị ẩn / đã gỡ
 * @param lockedAt null khi thread không bị khoá
 * @param editable người gọi là tác giả, thread đang hiển thị và chưa khoá
 * @param deletable người gọi là tác giả
 */
public record ForumThreadResponse(
    Long id,
    String title,
    ForumTopic topic,
    String excerpt,
    String content,
    ForumAuthorResponse author,
    long answerCount,
    boolean hasAcceptedAnswer,
    Long acceptedAnswerId,
    boolean locked,
    Instant lockedAt,
    Instant createdAt,
    Instant updatedAt,
    Instant lastAnswerAt,
    boolean editable,
    boolean deletable) {}
