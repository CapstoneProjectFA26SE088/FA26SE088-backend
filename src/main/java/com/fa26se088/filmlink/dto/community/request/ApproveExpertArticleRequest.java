package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotNull;

/**
 * UC44: Moderator duyệt bài vào Knowledge Base.
 *
 * @param version {@code version} của bài lúc Moderator đọc, để không duyệt nội dung đã bị sửa
 */
public record ApproveExpertArticleRequest(
    @NotNull(message = "Thiếu version của bài.") Integer version) {}
