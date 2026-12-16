package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UC44: Moderator không duyệt bài vào Knowledge Base.
 *
 * @param version {@code version} của bài lúc Moderator đọc, để không từ chối nội dung đã bị sửa
 */
public record RejectExpertArticleRequest(
    @NotNull(message = "Thiếu version của bài.") Integer version,
    @NotBlank(message = "Nhập lý do từ chối.")
        @Size(min = 10, max = 500, message = "Lý do từ chối từ 10 tới 500 ký tự.")
        String reason) {}
