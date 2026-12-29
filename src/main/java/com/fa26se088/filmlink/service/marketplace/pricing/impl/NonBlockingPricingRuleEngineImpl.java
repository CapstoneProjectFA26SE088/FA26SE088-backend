package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 4B (V4 Algo 6): KHÔNG bao giờ thoát sớm khi {@code LOW} confidence hay {@code
 * n_unique < 3}; luôn đánh giá và tích lũy đầy đủ mọi mã {@code PR-01}..{@code PR-10} và luôn trả
 * về {@code block = false}.
 */
@Component
public class NonBlockingPricingRuleEngineImpl implements NonBlockingPricingRuleEngine {

  private static final int MIN_SAMPLES = 3;

  @Override
  public RuleEvaluationResult evaluateSnapshotRules(RuleEvaluationInput input) {
    Set<PricingRuleCode> tags = EnumSet.noneOf(PricingRuleCode.class);

    // PR-01 & PR-02: Tukey soft & extreme fence checks on candidate price (if available)
    evaluateFenceTags(
        tags,
        input.candidatePriceVnd(),
        input.lowerSoftFenceVnd(),
        input.upperSoftFenceVnd(),
        input.lowerExtremeFenceVnd(),
        input.upperExtremeFenceVnd());

    // PR-03: Low confidence (n_unique < 3 or LOW tier) — DO NOT early return!
    if (input.uniqueSampleCount() < MIN_SAMPLES || input.confidenceTier() == ConfidenceTier.LOW) {
      tags.add(PricingRuleCode.PR_03);
    }

    // PR-04: PARTS_OR_REPAIR guardrail triggered (no upward extrapolation)
    if (input.partsOrRepairGuardrailTriggered()) {
      tags.add(PricingRuleCode.PR_04);
    }

    // PR-05: Comparable or fallback match (S_match < 1.0, loại trừ MatchLevel.NONE khi không có mẫu)
    if (input.matchLevel() != null
        && input.matchLevel() != MatchLevel.EXACT_MODEL
        && input.matchLevel() != MatchLevel.NONE
        && input.matchLevel().getMatchScore().compareTo(BigDecimal.ONE) < 0) {
      tags.add(PricingRuleCode.PR_05);
    }

    // PR-06: High dispersion (D = IQR / Q2 > dispersionHighThreshold)
    if (input.dispersionRatio() != null
        && input.config() != null
        && input.dispersionRatio().compareTo(input.config().dispersionHighThreshold()) > 0) {
      tags.add(PricingRuleCode.PR_06);
    }

    // PR-07: Asking-price-only cohort (chỉ gắn khi có ít nhất 1 mẫu rao bán)
    if (input.askingPriceOnly() && input.uniqueSampleCount() > 0) {
      tags.add(PricingRuleCode.PR_07);
    }

    // PR-08: Admin spam cluster alert (duplicate_ratio > tau_dup or same seller >= 3)
    if (input.flagPr08Spam()) {
      tags.add(PricingRuleCode.PR_08);
    }

    // PR-09: Stale reference data (median age > staleObservationDays)
    if (input.medianObservationAgeDays() != null
        && input.config() != null
        && input.medianObservationAgeDays() > input.config().staleObservationDays()) {
      tags.add(PricingRuleCode.PR_09);
    }

    // PR-10: Cold-start NEEDS_REVIEW fallback used
    if (input.needsReviewFallbackUsed()) {
      tags.add(PricingRuleCode.PR_10);
    }

    List<PricingRuleCode> ordered = List.copyOf(tags);
    boolean requiresJustification = tags.contains(PricingRuleCode.PR_02);
    return new RuleEvaluationResult(false, requiresJustification, ordered);
  }

  @Override
  public RuleEvaluationResult evaluateOfferRules(
      ReferencePriceSnapshot snapshot, Long proposedPriceVnd) {
    Set<PricingRuleCode> tags = EnumSet.noneOf(PricingRuleCode.class);

    // Giữ lại các thẻ ngữ cảnh dữ liệu từ snapshot (PR-03..PR-10), tính lại PR-01/PR-02 theo giá đề
    // xuất
    if (snapshot.getRuleTags() != null) {
      for (String rawCode : snapshot.getRuleTags()) {
        PricingRuleCode.fromCode(rawCode)
            .filter(c -> c != PricingRuleCode.PR_01 && c != PricingRuleCode.PR_02)
            .ifPresent(tags::add);
      }
    }

    evaluateFenceTags(
        tags,
        proposedPriceVnd,
        snapshot.getLowerSoftFenceVnd(),
        snapshot.getUpperSoftFenceVnd(),
        snapshot.getLowerExtremeFenceVnd(),
        snapshot.getUpperExtremeFenceVnd());

    List<PricingRuleCode> ordered = List.copyOf(tags);
    boolean requiresJustification = tags.contains(PricingRuleCode.PR_02);
    return new RuleEvaluationResult(false, requiresJustification, ordered);
  }

  private void evaluateFenceTags(
      Set<PricingRuleCode> tags,
      Long priceVnd,
      Long lowerSoft,
      Long upperSoft,
      Long lowerExtreme,
      Long upperExtreme) {
    if (priceVnd == null) {
      return;
    }
    if (lowerSoft != null && upperSoft != null && (priceVnd < lowerSoft || priceVnd > upperSoft)) {
      tags.add(PricingRuleCode.PR_01);
    }
    if (lowerExtreme != null
        && upperExtreme != null
        && (priceVnd < lowerExtreme || priceVnd > upperExtreme)) {
      tags.add(PricingRuleCode.PR_02);
    }
  }
}
