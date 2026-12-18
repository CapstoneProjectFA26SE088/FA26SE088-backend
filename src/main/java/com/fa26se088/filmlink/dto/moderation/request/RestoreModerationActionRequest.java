package com.fa26se088.filmlink.dto.moderation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UH-31: lý do hoàn tác, 10–500 ký tự. */
public record RestoreModerationActionRequest(
    @NotBlank(message = "Nhập lý do.") @Size(max = 500, message = "Lý do tối đa 500 ký tự.")
        String reason) {}
