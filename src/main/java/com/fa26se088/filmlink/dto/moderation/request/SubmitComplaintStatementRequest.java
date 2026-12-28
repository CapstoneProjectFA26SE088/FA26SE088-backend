package com.fa26se088.filmlink.dto.moderation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC51 / UC52: bổ sung giải trình của bên liên quan trong khiếu nại. */
public record SubmitComplaintStatementRequest(
    @NotBlank(message = "Nội dung giải trình không được để trống.")
        @Size(min = 20, max = 2000, message = "Nội dung giải trình phải từ 20 đến 2000 ký tự.")
        String content) {}
