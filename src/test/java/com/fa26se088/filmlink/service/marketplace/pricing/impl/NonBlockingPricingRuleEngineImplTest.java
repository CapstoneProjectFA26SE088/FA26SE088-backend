package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine.RuleEvaluationInput;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine.RuleEvaluationResult;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Kiểm thử đơn vị Layer 4B (V4 Algo 6): tích lũy đầy đủ PR-01..PR-10 không thoát sớm, block=false. */
class NonBlockingPricingRuleEngineImplTest {

  private final NonBlockingPricingRuleEngineImpl engine = new NonBlockingPricingRuleEngineImpl();
  private final ReferencePriceConfig config = defaultConfig();

  @Test
  @DisplayName("TC-RPE-A6-01 No-early-return proof: LOW confidence accumulates ALL 10 tags PR-01..PR-10 with block=false")
  void tcRpeA601_lowConfidenceWithAllConditions_accumulatesAllTenTagsNeverBlocks() {
    RuleEvaluationInput input =
        new RuleEvaluationInput(
            2, // < 3 -> PR-03
            ConfidenceTier.LOW, // LOW -> PR-03
            MatchLevel.FALLBACK_CATEGORY, // S_match 0.30 < 1.0 -> PR-05
            new BigDecimal("0.6500"), // > 0.50 -> PR-06
            true, // askingPriceOnly -> PR-07
            true, // flagPr08Spam -> PR-08
            true, // partsOrRepair -> PR-04
            true, // needsReviewFallback -> PR-10
            210L, // > 180d -> PR-09
            9_500_000L, // > U_soft (5M) & > U_extreme (7M) -> PR-01 & PR-02
            2_000_000L,
            5_000_000L,
            1_000_000L,
            7_000_000L,
            config);

    RuleEvaluationResult result = engine.evaluateSnapshotRules(input);

    assertThat(result.block()).isFalse();
    assertThat(result.requiresJustification()).isTrue();
    assertThat(result.ruleTags())
        .containsExactlyInAnyOrder(
            PricingRuleCode.PR_01,
            PricingRuleCode.PR_02,
            PricingRuleCode.PR_03,
            PricingRuleCode.PR_04,
            PricingRuleCode.PR_05,
            PricingRuleCode.PR_06,
            PricingRuleCode.PR_07,
            PricingRuleCode.PR_08,
            PricingRuleCode.PR_09,
            PricingRuleCode.PR_10);
  }

  @Test
  @DisplayName("TC-RPE-A6-02 evaluateOfferRules preserves snapshot context tags (PR-03..PR-10) and recomputes PR-01/PR-02")
  void tcRpeA602_evaluateOfferRules_preservesContextAndRecomputesFences() {
    ReferencePriceSnapshot snapshot = new ReferencePriceSnapshot();
    snapshot.setLowerSoftFenceVnd(2_500_000L);
    snapshot.setUpperSoftFenceVnd(4_500_000L);
    snapshot.setLowerExtremeFenceVnd(1_500_000L);
    snapshot.setUpperExtremeFenceVnd(5_500_000L);
    snapshot.setRuleTags(List.of("PR-01", "PR-02", "PR-07", "PR-10"));

    // Price inside soft fence: old PR-01/PR-02 cleared, PR-07 & PR-10 preserved
    RuleEvaluationResult inRange = engine.evaluateOfferRules(snapshot, 3_500_000L);
    assertThat(inRange.block()).isFalse();
    assertThat(inRange.requiresJustification()).isFalse();
    assertThat(inRange.tagCodes()).containsExactlyInAnyOrder("PR-07", "PR-10");

    // Price between soft and extreme fence: PR-01 only + context
    RuleEvaluationResult softOutlier = engine.evaluateOfferRules(snapshot, 5_000_000L);
    assertThat(softOutlier.block()).isFalse();
    assertThat(softOutlier.requiresJustification()).isFalse();
    assertThat(softOutlier.tagCodes()).containsExactlyInAnyOrder("PR-01", "PR-07", "PR-10");

    // Price beyond extreme fence (low or high): PR-01 + PR-02 + context, requiresJustification=true, block=false
    RuleEvaluationResult extremeOutlier = engine.evaluateOfferRules(snapshot, 1_000_000L);
    assertThat(extremeOutlier.block()).isFalse();
    assertThat(extremeOutlier.requiresJustification()).isTrue();
    assertThat(extremeOutlier.tagCodes())
        .containsExactlyInAnyOrder("PR-01", "PR-02", "PR-07", "PR-10");
  }

  @Test
  @DisplayName("TC-RPE-A6-03 Clean HIGH-confidence SOLD EXACT_MODEL snapshot inside fences emits empty ruleTags")
  void tcRpeA603_cleanHighConfidenceExactSold_emitsZeroTagsAndNeverBlocks() {
    RuleEvaluationInput input =
        new RuleEvaluationInput(
            20,
            ConfidenceTier.HIGH,
            MatchLevel.EXACT_MODEL,
            new BigDecimal("0.2000"),
            false,
            false,
            false,
            false,
            180L, // exactly 180 is NOT > 180
            3_800_000L,
            2_500_000L,
            5_000_000L,
            1_500_000L,
            6_500_000L,
            config);

    RuleEvaluationResult result = engine.evaluateSnapshotRules(input);

    assertThat(result.block()).isFalse();
    assertThat(result.requiresJustification()).isFalse();
    assertThat(result.ruleTags()).isEmpty();
  }

  @Test
  @DisplayName("TC-RPE-PA-A6-01 Phase A V4 Benchmark: worst-case PARTS_OR_REPAIR accumulates PR-02..PR-10 (plus PR-01) with block=false")
  void tcRpePaA601_phaseAV4Benchmark_worstCasePartsOrRepairFullAccumulation() {
    RuleEvaluationInput input =
        new RuleEvaluationInput(
            2, // n_unique = 2 -> PR-03
            ConfidenceTier.LOW, // LOW -> PR-03
            MatchLevel.COMPARABLE_VARIANT, // S_match 0.70 < 1.0 -> PR-05
            new BigDecimal("1.7500"), // D = 1.75 > 0.50 -> PR-06
            true, // ASKING_LISTING -> PR-07
            true, // flagPr08Spam = true -> PR-08
            true, // PARTS_OR_REPAIR -> PR-04
            true, // NEEDS_REVIEW fallback -> PR-10
            210L, // stale > 180d -> PR-09
            1_800_000L, // offer 1,800k > U_ext (1,600k) and > U_soft (1,075k) -> PR-01 & PR-02
            0L,
            1_075_000L,
            0L,
            1_600_000L,
            config);

    RuleEvaluationResult result = engine.evaluateSnapshotRules(input);
    System.out.printf(
        "[AUDIT-A6] worstCasePartsOrRepair -> block=%s, requiresJustification=%s, tags=%s%n",
        result.block(), result.requiresJustification(), result.tagCodes());

    assertThat(result.block()).isFalse();
    assertThat(result.requiresJustification()).isTrue();
    assertThat(result.ruleTags())
        .contains(
            PricingRuleCode.PR_02,
            PricingRuleCode.PR_03,
            PricingRuleCode.PR_04,
            PricingRuleCode.PR_05,
            PricingRuleCode.PR_06,
            PricingRuleCode.PR_07,
            PricingRuleCode.PR_08,
            PricingRuleCode.PR_09,
            PricingRuleCode.PR_10);
    // Because 1,800,000 > U_soft (1,075,000) as well as > U_ext (1,600,000), PR-01 is also emitted
    assertThat(result.ruleTags()).contains(PricingRuleCode.PR_01);
  }

  @Test
  @DisplayName("TC-RPE-A6-04 Empty MatchLevel.NONE cohort emits only PR-03 without false PR-05 or PR-07")
  void tcRpeA604_emptyNoneCohort_emitsOnlyPr03() {
    RuleEvaluationInput input =
        new RuleEvaluationInput(
            0,
            ConfidenceTier.LOW,
            MatchLevel.NONE,
            null,
            true,
            false,
            false,
            false,
            null,
            null,
            null,
            null,
            null,
            null,
            config);

    RuleEvaluationResult result = engine.evaluateSnapshotRules(input);

    assertThat(result.block()).isFalse();
    assertThat(result.requiresJustification()).isFalse();
    assertThat(result.ruleTags()).containsExactly(PricingRuleCode.PR_03);
  }

  private static ReferencePriceConfig defaultConfig() {
    ReferencePriceProperties p = new ReferencePriceProperties();
    return new ReferencePriceConfig(
        p.getEngineVersion(),
        p.getConfWeightSample(),
        p.getConfWeightMatch(),
        p.getConfWeightCondition(),
        p.getConfWeightRecency(),
        p.getConfNTarget(),
        p.getConfHalfLifeDays(),
        p.getConfGammaAsk(),
        p.getConfTierMediumMin(),
        p.getConfTierHighMin(),
        p.getDedupWindowDays(),
        p.getDedupSpamRatioThreshold(),
        p.getTukeyKSoft(),
        p.getTukeyKExtreme(),
        p.getDispersionHighThreshold(),
        p.getQuantileMethod(),
        p.getGradeFactorA(),
        p.getGradeFactorB(),
        p.getGradeFactorC(),
        p.getGradeFactorD(),
        p.getFuncFactorWorking(),
        p.getFuncFactorMinorIssue(),
        p.getFuncFactorPartsOrRepair(),
        p.getOpticalClaOffsetVnd(),
        p.getStaleObservationDays());
  }
}
