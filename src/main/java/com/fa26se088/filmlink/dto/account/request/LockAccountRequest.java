package com.fa26se088.filmlink.dto.account.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu khoá tài khoản người dùng bởi Admin (UC11, BR-36). */
public record LockAccountRequest(
    @NotBlank(message = "Lý do khoá tài khoản không được để trống.")
        @Size(min = 10, max = 500, message = "Lý do khoá tài khoản phải từ 10 đến 500 ký tự.")
        String reason,
    Boolean confirmOpenOrders) {}
