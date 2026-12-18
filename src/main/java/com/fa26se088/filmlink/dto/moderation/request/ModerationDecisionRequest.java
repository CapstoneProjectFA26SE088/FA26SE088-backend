package com.fa26se088.filmlink.dto.moderation.request;

import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ModerationDecision;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UC50: quyết định trên một nội dung.
 *
 * @param reason bắt buộc 10–500 ký tự khi HIDE / REMOVE, được gửi cho tác giả
 * @param authorSanction null = NONE
 * @param contentRevision lấy từ màn chi tiết Moderator đã đọc
 */
public record ModerationDecisionRequest(
    @NotNull(message = "Chọn quyết định.") ModerationDecision decision,
    @Size(max = 500, message = "Lý do tối đa 500 ký tự.") String reason,
    AuthorSanction authorSanction,
    @NotBlank(message = "Thiếu contentRevision.")
        @Size(max = 100, message = "contentRevision không hợp lệ.")
        String contentRevision) {}
