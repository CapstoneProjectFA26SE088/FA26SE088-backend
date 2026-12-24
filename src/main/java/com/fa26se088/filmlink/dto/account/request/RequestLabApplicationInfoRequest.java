package com.fa26se088.filmlink.dto.account.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Yêu cầu bổ sung thông tin hồ sơ đăng ký Film Lab từ Admin (UC08). */
public record RequestLabApplicationInfoRequest(
    @NotBlank(message = "Nội dung yêu cầu bổ sung không được để trống.")
        @Size(
            min = 10,
            max = 500,
            message = "Nội dung yêu cầu bổ sung phải có độ dài từ 10 đến 500 ký tự.")
        String message,
    @NotNull(message = "Phiên bản đơn (version) không được để trống.") Integer version) {}
