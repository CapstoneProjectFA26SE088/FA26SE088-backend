package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC31: yêu cầu Photographer phản đối bản ghi thu tiền PAY_AT_LAB của lab. */
public record DisputePayAtLabRequest(
    @NotBlank(message = "Lý do phản đối không được để trống.")
        @Size(min = 20, max = 2000, message = "Lý do phản đối phải từ 20 đến 2000 ký tự.")
        String reason) {}
