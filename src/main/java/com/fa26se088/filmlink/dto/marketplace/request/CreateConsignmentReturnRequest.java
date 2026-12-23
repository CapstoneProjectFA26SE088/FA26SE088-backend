package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Nội dung yêu cầu trả hàng ký gửi của người mua (UC66, BR-56). */
public record CreateConsignmentReturnRequest(
    @NotBlank(message = "Vui lòng nhập lý do yêu cầu trả hàng.")
        @Size(min = 20, max = 2000, message = "Lý do trả hàng phải từ 20 đến 2000 ký tự.")
        String reason) {}
