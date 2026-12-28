package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import java.math.BigDecimal;
import java.util.List;

/**
 * Layer 4B (V4 Algo 6): Bộ quy tắc không chặn ({@code block = false} trong mọi nhánh) tích lũy đầy
 * đủ toàn bộ thẻ kiểm toán {@code PR-01}..{@code PR-10} mà KHÔNG thoát sớm (no early return).
 */
public interface NonBlockingPricingRuleEngine {

  /** Đầu vào đánh giá tập thẻ kiểm toán cho một snapshot giá tham khảo. */
  record RuleEvaluationInput(
      int uniqueSampleCount,
      ConfidenceTier confidenceTier,
      MatchLevel matchLevel,
      BigDecimal dispersionRatio,
      boolean askingPriceOnly,
      boolean flagPr08Spam,
      boolean partsOrRepairGuardrailTriggered,
      boolean needsReviewFallbackUsed,
      Long medianObservationAgeDays,
      Long candidatePriceVnd,
      Long lowerSoftFenceVnd,
      Long upperSoftFenceVnd,
      Long lowerExtremeFenceVnd,
      Long upperExtremeFenceVnd,
      ReferencePriceConfig config) {}

  /** Kết quả đánh giá quy tắc: {@code block} luôn là {@code false} theo chính sách [D]. */
  record RuleEvaluationResult(
      boolean block, boolean requiresJustification, List<PricingRuleCode> ruleTags) {

    /** Trả về danh sách chuỗi mã quy tắc ("PR-01".."PR-10") để lưu JSONB. */
    public List<String> tagCodes() {
      return ruleTags.stream().map(PricingRuleCode::getCode).toList();
    }
  }

  /** Đánh giá và tích lũy toàn bộ thẻ {@code PR-01}..{@code PR-10} cho snapshot (không thoát sớm). */
  RuleEvaluationResult evaluateSnapshotRules(RuleEvaluationInput input);

  /**
   * Đối chiếu mức giá đề xuất với hàng rào Tukey của snapshot đã lưu và hợp nhất thẻ cảnh báo
   * ({@code block = false}).
   */
  RuleEvaluationResult evaluateOfferRules(ReferencePriceSnapshot snapshot, Long proposedPriceVnd);
}
