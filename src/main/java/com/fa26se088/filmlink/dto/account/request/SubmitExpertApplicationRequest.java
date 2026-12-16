package com.fa26se088.filmlink.dto.account.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC09: hồ sơ nâng cấp Expert. Định dạng từng link và tổng độ dài (≤ 500 ký tự) kiểm ở service.
 */
public record SubmitExpertApplicationRequest(
    @NotEmpty(message = "Cần ít nhất 1 link portfolio.")
        @Size(max = 3, message = "Tối đa 3 link portfolio.")
        List<String> portfolioUrls,
    @NotBlank(message = "Nhập mô tả kinh nghiệm.")
        @Size(min = 50, max = 2000, message = "Mô tả kinh nghiệm từ 50 tới 2000 ký tự.")
        String experienceSummary) {}
