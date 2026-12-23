package com.fa26se088.filmlink.dto.account.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Yêu cầu tạo tài khoản Moderator mới bởi Admin (UC11, BR-01, BR-05). */
public record CreateModeratorRequest(
    @NotBlank(message = "Email không được để trống.")
        @Email(message = "Email không đúng định dạng.")
        @Size(max = 255, message = "Email không được vượt quá 255 ký tự.")
        String email,
    @NotBlank(message = "Họ tên không được để trống.")
        @Size(min = 2, max = 100, message = "Họ tên phải từ 2 đến 100 ký tự.")
        String fullName) {}
