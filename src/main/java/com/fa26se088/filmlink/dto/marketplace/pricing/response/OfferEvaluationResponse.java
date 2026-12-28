package com.fa26se088.filmlink.dto.marketplace.pricing.response;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import java.util.List;

/**
 * Kết quả đối chiếu mức giá đề xuất với một {@code ReferencePriceSnapshot} (V4 Algo 6).
 *
 * <p>{@code block} luôn là {@code false}; {@code requiresExceptionReason} là {@code true} khi giá
 * đề xuất vượt hàng rào Tukey cực đoan ({@code PR-02}).
 */
public record OfferEvaluationResponse(
    Long snapshotId,
    Long proposedPriceVnd,
    boolean block,
    boolean requiresExceptionReason,
    List<String> ruleTags,
    ConfidenceTier confidenceTier,
    Long lowerSoftFenceVnd,
    Long upperSoftFenceVnd,
    Long lowerExtremeFenceVnd,
    Long upperExtremeFenceVnd) {}
