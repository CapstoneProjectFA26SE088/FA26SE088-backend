package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC38: câu trả lời của lab cho một đánh giá. */
public record ReplyLabReviewRequest(
    @NotBlank(message = "Nhập câu trả lời.")
        @Size(max = 1000, message = "Câu trả lời tối đa 1000 ký tự.")
        String reply) {}
