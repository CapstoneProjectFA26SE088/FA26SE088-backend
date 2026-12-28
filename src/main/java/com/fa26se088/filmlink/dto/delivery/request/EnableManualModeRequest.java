package com.fa26se088.filmlink.dto.delivery.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu Admin chuyển vận đơn sang chế độ thủ công (BR-41). */
public record EnableManualModeRequest(
    @NotBlank(message = "Lý do chuyển sang chế độ thủ công không được để trống.")
        @Size(
            min = 10,
            max = 500,
            message = "Lý do chuyển sang chế độ thủ công phải từ 10 đến 500 ký tự.")
        String reason) {}
