package com.fa26se088.filmlink.dto.account.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC10: lý do Admin từ chối hồ sơ Expert. */
public record RejectExpertApplicationRequest(
    @NotBlank(message = "Nhập lý do từ chối.")
        @Size(min = 10, max = 500, message = "Lý do từ chối từ 10 tới 500 ký tự.")
        String reason) {}
