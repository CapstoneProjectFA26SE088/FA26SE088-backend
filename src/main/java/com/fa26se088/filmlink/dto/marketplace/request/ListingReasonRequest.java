package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Lý do ẩn hoặc gỡ tin đăng ký gửi của Film Lab (UC48). */
public record ListingReasonRequest(
    @NotBlank(message = "Lý do không được để trống.")
        @Size(min = 10, max = 500, message = "Lý do phải có độ dài từ 10 đến 500 ký tự.")
        String reason) {}
