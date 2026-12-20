package com.fa26se088.filmlink.dto.community.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * UC50: ngữ cảnh để Moderator xem nội dung đúng chỗ. Trường không áp dụng cho loại nội dung thì
 * không có trong JSON.
 *
 * @param postId bình luận: bài chứa bình luận
 * @param postExcerpt bình luận: trích caption của bài, không có khi bài không có caption
 * @param filmLabId đánh giá: lab được đánh giá; bài feed: lab đăng bài PR
 * @param labName tên của {@code filmLabId}
 * @param rating đánh giá: số sao
 * @param labReply đánh giá: câu trả lời của lab, không có khi lab chưa trả lời
 * @param threadId câu trả lời Forum: thread chứa câu trả lời
 * @param threadTitle tiêu đề của {@code threadId}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ModerationContextResponse(
    Long postId,
    String postExcerpt,
    Long filmLabId,
    String labName,
    Short rating,
    String labReply,
    Long threadId,
    String threadTitle) {}
