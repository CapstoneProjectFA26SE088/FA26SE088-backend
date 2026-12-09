package com.fa26se088.filmlink.dto.ai.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;

/**
 * UC18: tham số xin gợi ý lab, nhận qua query string. Mọi tham số đều tuỳ chọn.
 *
 * <p>{@code lat} và {@code lng} đi cùng nhau (service kiểm, 400 {@code VALIDATION_ERROR}). Không gửi
 * toạ độ thì không lọc bán kính và bỏ yếu tố khoảng cách khỏi điểm.
 *
 * @param radiusKm bán kính tìm 1–50 km, mặc định 10; chỉ dùng khi có toạ độ
 * @param filmFormatId lọc cứng khổ phim (bộ lọc đang áp dụng)
 * @param filmProcessId lọc cứng quy trình (bộ lọc đang áp dụng)
 */
public record LabRecommendationRequest(
    @DecimalMin("-90") @DecimalMax("90") Double lat,
    @DecimalMin("-180") @DecimalMax("180") Double lng,
    @DecimalMin("1") @DecimalMax("50") Double radiusKm,
    @Positive Long filmFormatId,
    @Positive Long filmProcessId) {}
