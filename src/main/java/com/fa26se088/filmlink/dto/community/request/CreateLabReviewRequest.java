package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC37: phần {@code data} khi tạo đánh giá lab. */
public record CreateLabReviewRequest(
    @NotNull(message = "Chọn số sao từ 1 tới 5.")
        @Min(value = 1, message = "Số sao từ 1 tới 5.")
        @Max(value = 5, message = "Số sao từ 1 tới 5.")
        Integer rating,
    @NotBlank(message = "Nhập nội dung đánh giá.")
        @Size(min = 20, max = 2000, message = "Nội dung đánh giá từ 20 tới 2000 ký tự.")
        String content) {}
