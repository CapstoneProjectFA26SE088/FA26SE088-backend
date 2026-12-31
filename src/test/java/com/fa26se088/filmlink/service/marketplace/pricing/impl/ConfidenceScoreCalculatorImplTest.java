package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.service.marketplace.pricing.ConfidenceScoreCalculator.ConfidenceScoreResult;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Kiểm thử toán học Layer 4A (V4 Algo 5): điểm tin cậy S_conf, phân rã độ mới T_half=180d, chuẩn hóa trọng số. */
class ConfidenceScoreCalculatorImplTest {

  private static final Instant NOW = Instant.parse("2026-12-29T00:00:00Z");

  private final ConfidenceScoreCalculatorImpl calculator = new ConfidenceScoreCalculatorImpl();
  private final ReferencePriceConfig defaultCfg = config(0.35, 0.25, 0.25, 0.15);

  @Test
  @DisplayName("TC-RPE-A5-01 Exact exponential recency decay at 0d, 180d (T_half), 360d for SOLD vs ASKING")
  void tcRpeA501_recencyDecayHalfLife180Days_exactSoldAndAsking() {
    List<MarketPriceObservation> freshSold = List.of(obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 0));
    List<MarketPriceObservation> halfLifeSold = List.of(obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 180));
    List<MarketPriceObservation> doubleHalfLifeSold = List.of(obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 360));

    ConfidenceScoreResult r0 =
        calculator.calculate(freshSold, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    ConfidenceScoreResult r180 =
        calculator.calculate(halfLifeSold, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    ConfidenceScoreResult r360 =
        calculator.calculate(doubleHalfLifeSold, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);

    assertThat(r0.recencyScore()).isEqualByComparingTo(new BigDecimal("1.0000"));
    assertThat(r180.recencyScore()).isEqualByComparingTo(new BigDecimal("0.5000"));
    assertThat(r360.recencyScore()).isEqualByComparingTo(new BigDecimal("0.2500"));

    // ASKING_LISTING applies gamma_ASK = 0.50
    ConfidenceScoreResult ask0 =
        calculator.calculate(freshSold, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);
    ConfidenceScoreResult ask180 =
        calculator.calculate(halfLifeSold, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);

    assertThat(ask0.recencyScore()).isEqualByComparingTo(new BigDecimal("0.5000"));
    assertThat(ask180.recencyScore()).isEqualByComparingTo(new BigDecimal("0.2500"));
  }

  @Test
  @DisplayName("TC-RPE-A5-02 V4 Theorem Proof: 25 ungraded Chợ Tốt ASKING cap at MEDIUM (0.7000 < 0.75); 20 graded SOLD reach HIGH (1.0000)")
  void tcRpeA502_ungradedAskingNeverHigh_gradedSoldReachesHigh() {
    List<MarketPriceObservation> choTotUngraded25 =
        IntStream.range(0, 25)
            .mapToObj(i -> obs(null, ObservationEligibility.NEEDS_REVIEW, 0))
            .toList();

    ConfidenceScoreResult askResult =
        calculator.calculate(
            choTotUngraded25, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);

    // S_sample = 1.00, S_match = 1.00, S_condition = 0.10, S_recency = 0.50
    // S_conf = 0.35*1 + 0.25*1 + 0.25*0.10 + 0.15*0.50 = 0.7000 -> MEDIUM (NEVER HIGH!)
    assertThat(askResult.sampleScore()).isEqualByComparingTo(new BigDecimal("1.0000"));
    assertThat(askResult.matchScore()).isEqualByComparingTo(new BigDecimal("1.0000"));
    assertThat(askResult.conditionScore()).isEqualByComparingTo(new BigDecimal("0.1000"));
    assertThat(askResult.recencyScore()).isEqualByComparingTo(new BigDecimal("0.5000"));
    assertThat(askResult.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.7000"));
    assertThat(askResult.confidenceTier()).isEqualTo(ConfidenceTier.MEDIUM);

    List<MarketPriceObservation> internalSold20 =
        IntStream.range(0, 20)
            .mapToObj(i -> obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 0))
            .toList();

    ConfidenceScoreResult soldResult =
        calculator.calculate(
            internalSold20, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);

    assertThat(soldResult.confidenceScore()).isEqualByComparingTo(new BigDecimal("1.0000"));
    assertThat(soldResult.confidenceTier()).isEqualTo(ConfidenceTier.HIGH);
  }

  @Test
  @DisplayName("TC-RPE-A5-03 Hard sample gate forces LOW tier when n_unique < 3 regardless of S_conf")
  void tcRpeA503_lessThanThreeSamples_forcesLowTierEvenWithHighScore() {
    List<MarketPriceObservation> twoFreshSold =
        List.of(
            obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 0),
            obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 0));

    // S_sample=0.10, S_match=1.0, S_cond=1.0, S_rec=1.0 -> S_conf = 0.035+0.25+0.25+0.15 = 0.6850 >= 0.55
    ConfidenceScoreResult result =
        calculator.calculate(
            twoFreshSold, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);

    assertThat(result.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.6850"));
    assertThat(result.confidenceTier()).isEqualTo(ConfidenceTier.LOW);
  }

  @Test
  @DisplayName("TC-RPE-A5-04 Dynamic weight normalization nw_k = w_k / sum(w) produces identical score")
  void tcRpeA504_unnormalizedWeights_normalizedToIdenticalConfidenceScore() {
    List<MarketPriceObservation> cohort =
        List.of(
            obs(ConditionGrade.A, ObservationEligibility.ELIGIBLE, 10),
            obs(ConditionGrade.B, ObservationEligibility.NEEDS_REVIEW, 30),
            obs(null, ObservationEligibility.NEEDS_REVIEW, 60),
            obs(ConditionGrade.C, ObservationEligibility.ELIGIBLE, 90));

    ReferencePriceConfig doubledWeights = config(0.70, 0.50, 0.50, 0.30);

    ConfidenceScoreResult rDefault =
        calculator.calculate(
            cohort, MatchLevel.COMPARABLE_VARIANT, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    ConfidenceScoreResult rDoubled =
        calculator.calculate(
            cohort, MatchLevel.COMPARABLE_VARIANT, PriceSpaceType.SOLD_TRANSACTION, doubledWeights, NOW);

    assertThat(rDoubled.confidenceScore()).isEqualByComparingTo(rDefault.confidenceScore());
    assertThat(rDoubled.confidenceTier()).isEqualTo(rDefault.confidenceTier());
  }

  @Test
  @DisplayName("TC-RPE-A5-05 Exact statistical median observation age for even and odd cohorts (prevents false PR-09)")
  void tcRpeA505_medianObservationAgeDays_exactEvenAndOdd() {
    // Even cohort: [170, 170, 190, 190] -> exact median is (170 + 190)/2 = 180 (NOT stale > 180!)
    List<MarketPriceObservation> evenCohort =
        List.of(
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 170),
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 170),
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 190),
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 190));

    ConfidenceScoreResult evenResult =
        calculator.calculate(
            evenCohort, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    assertThat(evenResult.medianObservationAgeDays()).isEqualTo(180L);

    // Odd cohort: [100, 185, 220] -> exact median is 185 (stale > 180)
    List<MarketPriceObservation> oddCohort =
        List.of(
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 220),
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 100),
            obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 185));

    ConfidenceScoreResult oddResult =
        calculator.calculate(
            oddCohort, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    assertThat(oddResult.medianObservationAgeDays()).isEqualTo(185L);
  }

  @Test
  @DisplayName("TC-RPE-PA-A5-01 Phase A V4 Benchmark: 3 mandatory sanity tests, Rebel G n=1, and (2,1,1,1) weight normalization")
  void tcRpePaA501_phaseAV4Benchmark_printsAndAssertsExactConfidenceScores() {
    // 1. 3 unverified ASKING_LISTING (deltaDays=0, missing grade) -> 0.4025 (LOW)
    List<MarketPriceObservation> ask3 =
        IntStream.range(0, 3)
            .mapToObj(i -> obs(null, ObservationEligibility.NEEDS_REVIEW, 0))
            .toList();
    ConfidenceScoreResult rAsk3 =
        calculator.calculate(ask3, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);
    printConfidence("3 unverified ASKING (0d, null grade)", rAsk3);
    assertThat(rAsk3.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.4025"));
    assertThat(rAsk3.confidenceTier()).isEqualTo(ConfidenceTier.LOW);

    // 2. 20 noisy ASKING_LISTING (deltaDays=0, missing grade) -> 0.7000 (MEDIUM < HIGH)
    List<MarketPriceObservation> ask20 =
        IntStream.range(0, 20)
            .mapToObj(i -> obs(null, ObservationEligibility.NEEDS_REVIEW, 0))
            .toList();
    ConfidenceScoreResult rAsk20 =
        calculator.calculate(ask20, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);
    printConfidence("20 noisy ASKING (0d, null grade)", rAsk20);
    assertThat(rAsk20.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.7000"));
    assertThat(rAsk20.confidenceTier()).isEqualTo(ConfidenceTier.MEDIUM);

    // 3. 10 clean 60-day internal SOLD_TRANSACTION (ELIGIBLE, Grade B) -> ~0.7941 (HIGH >= 0.75)
    List<MarketPriceObservation> sold10 =
        IntStream.range(0, 10)
            .mapToObj(i -> obs(ConditionGrade.B, ObservationEligibility.ELIGIBLE, 60))
            .toList();
    ConfidenceScoreResult rSold10 =
        calculator.calculate(sold10, MatchLevel.EXACT_MODEL, PriceSpaceType.SOLD_TRANSACTION, defaultCfg, NOW);
    printConfidence("10 clean 60d SOLD (ELIGIBLE, Grade B)", rSold10);
    assertThat(rSold10.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.7941"));
    assertThat(rSold10.confidenceTier()).isEqualTo(ConfidenceTier.HIGH);

    // 4. Canon Rebel G post-dedup (n=1 asking, deltaDays=0, missing grade) -> 0.3675 (LOW)
    List<MarketPriceObservation> rebel1 =
        List.of(obs(null, ObservationEligibility.NEEDS_REVIEW, 0));
    ConfidenceScoreResult rRebel1 =
        calculator.calculate(rebel1, MatchLevel.EXACT_MODEL, PriceSpaceType.ASKING_LISTING, defaultCfg, NOW);
    printConfidence("Canon Rebel G post-dedup (n=1 ASKING)", rRebel1);
    assertThat(rRebel1.confidenceScore()).isEqualByComparingTo(new BigDecimal("0.3675"));
    assertThat(rRebel1.confidenceTier()).isEqualTo(ConfidenceTier.LOW);

    // 5. Unnormalized weights (2, 1, 1, 1) normalize identically to (0.40, 0.20, 0.20, 0.20) within [0, 1]
    ReferencePriceConfig unnormCfg = config(2.0, 1.0, 1.0, 1.0);
    ReferencePriceConfig normCfg = config(0.40, 0.20, 0.20, 0.20);
    ConfidenceScoreResult rUnnorm =
        calculator.calculate(sold10, MatchLevel.COMPARABLE_VARIANT, PriceSpaceType.SOLD_TRANSACTION, unnormCfg, NOW);
    ConfidenceScoreResult rNorm =
        calculator.calculate(sold10, MatchLevel.COMPARABLE_VARIANT, PriceSpaceType.SOLD_TRANSACTION, normCfg, NOW);
    printConfidence("Unnormalized weights (2,1,1,1)", rUnnorm);
    printConfidence("Normalized weights (0.40,0.20,0.20,0.20)", rNorm);
    assertThat(rUnnorm.confidenceScore()).isEqualByComparingTo(rNorm.confidenceScore());
    assertThat(rUnnorm.confidenceScore())
        .isGreaterThanOrEqualTo(BigDecimal.ZERO)
        .isLessThanOrEqualTo(BigDecimal.ONE);
    assertThat(rUnnorm.confidenceTier()).isEqualTo(rNorm.confidenceTier());
  }

  private static void printConfidence(String label, ConfidenceScoreResult r) {
    System.out.printf(
        "[AUDIT-A5] %s -> S_sample=%s, S_match=%s, S_cond=%s, S_rec=%s, S_conf=%s, tier=%s, medianAge=%sd%n",
        label,
        r.sampleScore(),
        r.matchScore(),
        r.conditionScore(),
        r.recencyScore(),
        r.confidenceScore(),
        r.confidenceTier(),
        r.medianObservationAgeDays());
  }

  private static MarketPriceObservation obs(
      ConditionGrade grade, ObservationEligibility eligibility, long ageDays) {
    MarketPriceObservation o = new MarketPriceObservation();
    o.setConditionGrade(grade);
    o.setEligibility(eligibility);
    o.setObservedAt(NOW.minus(Duration.ofDays(ageDays)));
    return o;
  }

  private static ReferencePriceConfig config(double w1, double w2, double w3, double w4) {
    ReferencePriceProperties p = new ReferencePriceProperties();
    return new ReferencePriceConfig(
        p.getEngineVersion(),
        BigDecimal.valueOf(w1),
        BigDecimal.valueOf(w2),
        BigDecimal.valueOf(w3),
        BigDecimal.valueOf(w4),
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
