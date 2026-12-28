package com.fa26se088.filmlink.dto.marketplace.pricing.request;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Yêu cầu Admin rà soát và xử lý một bản ghi ngoại lệ giá ({@code PR-02} cực đoan hoặc {@code
 * PR-08} cụm tin spam).
 *
 * @param status trạng thái kết luận ({@code ACKNOWLEDGED} hoặc {@code FLAGGED}; không cho phép đặt
 *     lại {@code PENDING})
 * @param adminNotes ghi chú rà soát của Admin (tối đa 500 ký tự, tùy chọn)
 */
public record ReviewPriceExceptionRequest(
    @NotNull(message = "Trạng thái rà soát không được để trống.") PriceExceptionReviewStatus status,
    @Size(max = 500, message = "Ghi chú rà soát không được vượt quá 500 ký tự.")
        String adminNotes) {}
