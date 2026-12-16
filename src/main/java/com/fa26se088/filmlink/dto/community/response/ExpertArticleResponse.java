package com.fa26se088.filmlink.dto.community.response;

import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Bài Expert (UC42–UC44).
 *
 * @param content chỉ có ở chi tiết bài; danh sách không có trường này
 * @param excerpt tối đa 200 ký tự đầu của nội dung
 * @param kbRejectionReason chỉ tác giả và Moderator / Admin thấy, và chỉ khi bài bị từ chối
 * @param version tăng mỗi lần bài đổi; Moderator gửi lại khi duyệt / từ chối
 * @param editable người gọi là tác giả và bài còn {@code PUBLISHED}
 */
public record ExpertArticleResponse(
    Long id,
    String title,
    ExpertArticleCategory category,
    @JsonInclude(JsonInclude.Include.NON_NULL) String content,
    String excerpt,
    ExpertArticleStatus status,
    ExpertArticleKbStatus kbStatus,
    boolean inKnowledgeBase,
    @JsonInclude(JsonInclude.Include.NON_NULL) String kbRejectionReason,
    ExpertArticleAuthorResponse author,
    Instant createdAt,
    Instant updatedAt,
    Integer version,
    boolean editable) {}
