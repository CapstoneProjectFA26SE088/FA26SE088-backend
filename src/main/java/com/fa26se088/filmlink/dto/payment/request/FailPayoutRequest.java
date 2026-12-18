package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Admin ghi nhận đợt chi trả chuyển khoản thất bại kèm lý do (UH-24). */
public record FailPayoutRequest(
    @NotBlank(message = "Lý do chuyển khoản thất bại không được để trống")
    @Size(
        min = 5,
        max = 500,
        message = "Lý do chuyển khoản thất bại phải từ 5 đến 500 ký tự")
    String failureReason) {}
