package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Thread trong danh sách (UC41).
 *
 * @param excerpt tối đa 200 ký tự đầu của nội dung
 * @param answerCount số câu trả lời đang hiển thị
 * @param hasAcceptedAnswer có câu hay nhất và câu đó đang hiển thị
 * @param lastAnswerAt null khi chưa có câu trả lời nào đang hiển thị
 * @param status chỉ có ở danh sách "thread của tôi"; danh sách công khai không có trường này
 */
public record ForumThreadSummaryResponse(
    Long id,
    String title,
    ForumTopic topic,
    String excerpt,
    ForumAuthorResponse author,
    long answerCount,
    boolean hasAcceptedAnswer,
    boolean locked,
    Instant createdAt,
    Instant lastAnswerAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) ContentStatus status) {}
