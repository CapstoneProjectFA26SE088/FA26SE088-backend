package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheckId;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckCode;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckResult;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.QuantileMethod;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import com.fa26se088.filmlink.service.marketplace.pricing.StatisticalValuationCalculator.StatisticalValuationResult;
import com.fa26se088.filmlink.service.marketplace.pricing.impl.ConditionReportValuationProfileExtractor.ConditionValuationProfile;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Kiểm thử toán học V4 Algo 3 (Quantile, Tukey Fences, Dispersion) &amp; Algo 4 (Scale-First + CLA
 * Offset-Second, Guardrail PR-04, chống trừ kép ConditionReportValuationProfileExtractor).
 */
class StatisticalValuationCalculatorImplTest {

  private final StatisticalValuationCalculatorImpl calculator =
      new StatisticalValuationCalculatorImpl();
  private final ConditionReportValuationProfileExtractor profileExtractor =
      new ConditionReportValuationProfileExtractor();

  @Test
  @DisplayName("TC-RPE-A3-01 Exact Q1/Q2/Q3/IQR/Tukey fences & dispersion for LINEAR_INTERPOLATION and NEAREST_RANK")
  void tcRpeA301_quantilesTukeyFencesAndDispersion_exactMath() {
    // Real-world Chợ Tốt Canon AE-1 Program prices (unsorted input to verify internal sort)
    List<MarketPriceObservation> cohort =
        List.of(
            obs(4_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(1_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(3_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(2_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false));

    StatisticalValuationResult linear =
        calculator.calculate(
            cohort,
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    // Sorted: [1M, 2M, 3M, 4M]
    // Q1 = 1.75M, Q2 = 2.50M, Q3 = 3.25M, IQR = 1.50M
    // L_soft = max(0, 1.75M - 2.25M) = 0, U_soft = 3.25M + 2.25M = 5.50M
    // L_extreme = max(0, 1.75M - 4.50M) = 0, U_extreme = 3.25M + 4.50M = 7.75M
    // Dispersion = 1.50M / 2.50M = 0.6000
    assertThat(linear.q1Vnd()).isEqualTo(1_750_000L);
    assertThat(linear.q2MedianVnd()).isEqualTo(2_500_000L);
    assertThat(linear.q3Vnd()).isEqualTo(3_250_000L);
    assertThat(linear.iqrVnd()).isEqualTo(1_500_000L);
    assertThat(linear.lowerSoftFenceVnd()).isZero();
    assertThat(linear.upperSoftFenceVnd()).isEqualTo(5_500_000L);
    assertThat(linear.lowerExtremeFenceVnd()).isZero();
    assertThat(linear.upperExtremeFenceVnd()).isEqualTo(7_750_000L);
    assertThat(linear.dispersionRatio()).isEqualByComparingTo(new BigDecimal("0.6000"));
    assertThat(linear.suggestedPriceVnd()).isEqualTo(2_500_000L);

    StatisticalValuationResult nearest =
        calculator.calculate(
            cohort,
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            configWith(QuantileMethod.NEAREST_RANK));

    // Nearest rank on n=4: ceil(0.25*4)=1 -> 1M, ceil(0.5*4)=2 -> 2M, ceil(0.75*4)=3 -> 3M
    assertThat(nearest.q1Vnd()).isEqualTo(1_000_000L);
    assertThat(nearest.q2MedianVnd()).isEqualTo(2_000_000L);
    assertThat(nearest.q3Vnd()).isEqualTo(3_000_000L);
    assertThat(nearest.iqrVnd()).isEqualTo(2_000_000L);
    assertThat(nearest.upperSoftFenceVnd()).isEqualTo(6_000_000L);
    assertThat(nearest.upperExtremeFenceVnd()).isEqualTo(9_000_000L);
    assertThat(nearest.dispersionRatio()).isEqualByComparingTo(new BigDecimal("1.0000"));
  }

  @Test
  @DisplayName("TC-RPE-A3-02 Real Chợ Tốt Canon AE-1 Program 7-sample cohort computes tight positive Tukey fences")
  void tcRpeA302_choTotSevenSampleCohort_positiveFences() {
    List<MarketPriceObservation> cohort =
        List.of(
            obs(2_800_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(3_200_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(3_500_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(3_800_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(4_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(4_200_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(4_600_000L, ConditionGrade.B, FunctionalStatus.WORKING, false));

    StatisticalValuationResult res =
        calculator.calculate(
            cohort,
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    // n=7: Q1 h=2.5 -> avg(3.2M,3.5M)=3.35M; Q2 h=4 -> 3.8M; Q3 h=5.5 -> avg(4.0M,4.2M)=4.1M
    // IQR = 750,000; L_soft = 3.35M - 1.125M = 2.225M; U_soft = 4.1M + 1.125M = 5.225M
    // L_extreme = 3.35M - 2.25M = 1.1M; U_extreme = 4.1M + 2.25M = 6.35M
    // Dispersion = 750,000 / 3,800,000 = 0.1974
    assertThat(res.q1Vnd()).isEqualTo(3_350_000L);
    assertThat(res.q2MedianVnd()).isEqualTo(3_800_000L);
    assertThat(res.q3Vnd()).isEqualTo(4_100_000L);
    assertThat(res.iqrVnd()).isEqualTo(750_000L);
    assertThat(res.lowerSoftFenceVnd()).isEqualTo(2_225_000L);
    assertThat(res.upperSoftFenceVnd()).isEqualTo(5_225_000L);
    assertThat(res.lowerExtremeFenceVnd()).isEqualTo(1_100_000L);
    assertThat(res.upperExtremeFenceVnd()).isEqualTo(6_350_000L);
    assertThat(res.dispersionRatio()).isEqualByComparingTo(new BigDecimal("0.1974"));
  }

  @Test
  @DisplayName("TC-RPE-A4-01 Algebraic order proof: Scale FIRST, subtract Delta_opt CLA offset SECOND")
  void tcRpeA401_scaleFirstThenOpticalOffset_exactV4AlgebraicOrder() {
    // Obs: 4,000,000 VND, Grade A (1.00), WORKING (1.00), clean optics (0)
    // Target: Grade C (0.70), WORKING (1.00), optical fungus (Delta_opt = 400,000)
    // Correct V4 order: 4,000,000 * (0.70 / 1.00) - 400,000 = 2,800,000 - 400,000 = 2,400,000
    // Wrong order (subtract first): (4,000,000 - 400,000) * 0.70 = 2,520,000
    List<MarketPriceObservation> cleanGradeA =
        List.of(obs(4_000_000L, ConditionGrade.A, FunctionalStatus.WORKING, false));

    StatisticalValuationResult res =
        calculator.calculate(
            cleanGradeA,
            ConditionGrade.C,
            FunctionalStatus.WORKING,
            true,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    assertThat(res.suggestedPriceVnd()).isEqualTo(2_400_000L);
    assertThat(res.partsOrRepairGuardrailTriggered()).isFalse();

    // Reverse direction: Obs has fungus (2,400,000, Grade C, WORKING), Target is clean Grade A
    // 2,400,000 * (1.00 / 0.70) - (0 - 400,000) = 3,428,571.42857143 + 400,000 = 3,828,571
    List<MarketPriceObservation> fungusGradeC =
        List.of(obs(2_400_000L, ConditionGrade.C, FunctionalStatus.WORKING, true));

    StatisticalValuationResult reverse =
        calculator.calculate(
            fungusGradeC,
            ConditionGrade.A,
            FunctionalStatus.WORKING,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    assertThat(reverse.suggestedPriceVnd()).isEqualTo(3_828_571L);
  }

  @Test
  @DisplayName("TC-RPE-A4-02 PR-04 Hard Guardrail: NEVER extrapolate PARTS_OR_REPAIR upward to WORKING/MINOR_ISSUE")
  void tcRpeA402_partsOrRepairGuardrail_neverExtrapolatesUpward() {
    // Cohort with 1 PARTS_OR_REPAIR (1M) + 2 WORKING (4M, 4.4M) -> PARTS_OR_REPAIR skipped, median of [4M, 4.4M] = 4.2M
    List<MarketPriceObservation> mixed =
        List.of(
            obs(1_000_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(4_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
            obs(4_400_000L, ConditionGrade.B, FunctionalStatus.WORKING, false));

    StatisticalValuationResult mixedRes =
        calculator.calculate(
            mixed,
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    assertThat(mixedRes.partsOrRepairGuardrailTriggered()).isTrue();
    assertThat(mixedRes.suggestedPriceVnd()).isEqualTo(4_200_000L);

    // Cohort with ONLY PARTS_OR_REPAIR -> suggestedPriceVnd must be null (no upward extrapolation)
    List<MarketPriceObservation> allBroken =
        List.of(
            obs(900_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(1_100_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false));

    StatisticalValuationResult brokenOnlyRes =
        calculator.calculate(
            allBroken,
            ConditionGrade.B,
            FunctionalStatus.MINOR_ISSUE,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    assertThat(brokenOnlyRes.partsOrRepairGuardrailTriggered()).isTrue();
    assertThat(brokenOnlyRes.suggestedPriceVnd()).isNull();
  }

  @Test
  @DisplayName("TC-RPE-A4-03 PARTS_OR_REPAIR target scales WORKING downward (0.45) and triggers PR-04")
  void tcRpeA403_partsOrRepairTarget_scalesDownwardAndFlagsPr04() {
    // Obs: 4,000,000 Grade B (0.85) WORKING (1.00) -> Target: Grade D (0.50) PARTS_OR_REPAIR (0.45)
    // 4,000,000 * (0.50 / 0.85) * (0.45 / 1.00) = 4,000,000 * 0.58823529 * 0.45 = 1,058,823.522 -> 1,058,824
    List<MarketPriceObservation> workingObs =
        List.of(obs(4_000_000L, ConditionGrade.B, FunctionalStatus.WORKING, false));

    StatisticalValuationResult res =
        calculator.calculate(
            workingObs,
            ConditionGrade.D,
            FunctionalStatus.PARTS_OR_REPAIR,
            false,
            configWith(QuantileMethod.LINEAR_INTERPOLATION));

    assertThat(res.partsOrRepairGuardrailTriggered()).isTrue();
    assertThat(res.suggestedPriceVnd()).isEqualTo(1_058_824L);
  }

  @Test
  @DisplayName("TC-RPE-A4-04 ProfileExtractor prevents double deduction across cosmetic, optical, and functional checks")
  void tcRpeA404_profileExtractor_preventsDoubleDeduction() {
    ConditionReport gradeC = new ConditionReport();
    gradeC.setOverallGrade(ConditionGrade.C);

    // Cosmetic defect alone -> WORKING (no I_func double deduction with Factor(C))
    ConditionValuationProfile cosmeticOnly =
        profileExtractor.extract(
            gradeC, List.of(check(ConditionCheckCode.COSMETIC_CONDITION, ConditionCheckResult.DEFECTIVE)));
    assertThat(cosmeticOnly.functionalStatus()).isEqualTo(FunctionalStatus.WORKING);
    assertThat(cosmeticOnly.hasOpticalDefect()).isFalse();

    // Optical defect (FUNGUS) alone -> hasOpticalDefect=true, functionalStatus=WORKING (no double deduction)
    ConditionValuationProfile opticalOnly =
        profileExtractor.extract(
            gradeC, List.of(check(ConditionCheckCode.FUNGUS, ConditionCheckResult.DEFECTIVE)));
    assertThat(opticalOnly.functionalStatus()).isEqualTo(FunctionalStatus.WORKING);
    assertThat(opticalOnly.hasOpticalDefect()).isTrue();

    // Light meter defective on Grade C -> MINOR_ISSUE
    ConditionValuationProfile minorIssue =
        profileExtractor.extract(
            gradeC, List.of(check(ConditionCheckCode.LIGHT_METERING, ConditionCheckResult.DEFECTIVE)));
    assertThat(minorIssue.functionalStatus()).isEqualTo(FunctionalStatus.MINOR_ISSUE);
    assertThat(minorIssue.hasOpticalDefect()).isFalse();

    // Critical SHUTTER defective on Grade D -> PARTS_OR_REPAIR
    ConditionReport gradeD = new ConditionReport();
    gradeD.setOverallGrade(ConditionGrade.D);
    ConditionValuationProfile broken =
        profileExtractor.extract(
            gradeD,
            List.of(
                check(ConditionCheckCode.SHUTTER, ConditionCheckResult.DEFECTIVE),
                check(ConditionCheckCode.HAZE, ConditionCheckResult.DEFECTIVE)));
    assertThat(broken.functionalStatus()).isEqualTo(FunctionalStatus.PARTS_OR_REPAIR);
    assertThat(broken.hasOpticalDefect()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-PA-A3-01 Phase A V4 Benchmark: Algo 3 quantiles, IQR, Tukey fences, dispersion & n=1 null handling")
  void tcRpePaA301_phaseAV4Benchmark_algo3ExactMetrics() {
    ReferencePriceConfig linearCfg = configWith(QuantileMethod.LINEAR_INTERPOLATION);
    ReferencePriceConfig nearestCfg = configWith(QuantileMethod.NEAREST_RANK);

    // 1. Minolta SRT 101 clean body (n=2: 1,100k; 1,200k)
    StatisticalValuationResult srtClean =
        calculator.calculate(
            List.of(
                obs(1_100_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(1_200_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            linearCfg);
    printValuation("Minolta SRT 101 clean (n=2, LINEAR)", srtClean);
    assertThat(srtClean.q1Vnd()).isEqualTo(1_125_000L);
    assertThat(srtClean.q2MedianVnd()).isEqualTo(1_150_000L);
    assertThat(srtClean.q3Vnd()).isEqualTo(1_175_000L);
    assertThat(srtClean.iqrVnd()).isEqualTo(50_000L);
    assertThat(srtClean.lowerSoftFenceVnd()).isEqualTo(1_050_000L);
    assertThat(srtClean.upperSoftFenceVnd()).isEqualTo(1_250_000L);
    assertThat(srtClean.lowerExtremeFenceVnd()).isEqualTo(975_000L);
    assertThat(srtClean.upperExtremeFenceVnd()).isEqualTo(1_325_000L);
    assertThat(srtClean.dispersionRatio()).isEqualByComparingTo(new BigDecimal("0.0435"));

    // Contrast: unfiltered 1,600k combo mixed into Minolta SRT 101 cohort (n=3) -> 5x IQR explosion
    StatisticalValuationResult srtUnfiltered =
        calculator.calculate(
            List.of(
                obs(1_100_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(1_200_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(1_600_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            linearCfg);
    printValuation("Minolta SRT 101 + unfiltered 1,600k combo (n=3, LINEAR)", srtUnfiltered);
    assertThat(srtUnfiltered.iqrVnd()).isEqualTo(250_000L);
    assertThat(srtUnfiltered.iqrVnd() / srtClean.iqrVnd()).isEqualTo(5L);

    // 2. Pentax Spotmatic SP (n=2: 749k; 800k)
    StatisticalValuationResult spotmatic =
        calculator.calculate(
            List.of(
                obs(749_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(800_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            linearCfg);
    printValuation("Pentax Spotmatic SP (n=2, LINEAR)", spotmatic);
    assertThat(spotmatic.q1Vnd()).isEqualTo(761_750L);
    assertThat(spotmatic.q2MedianVnd()).isEqualTo(774_500L);
    assertThat(spotmatic.q3Vnd()).isEqualTo(787_250L);
    assertThat(spotmatic.iqrVnd()).isEqualTo(25_500L);

    // 3. Konica C35 family (n=6: 100k, 200k, 300k, 450k, 550k, 550k)
    StatisticalValuationResult konica =
        calculator.calculate(
            List.of(
                obs(100_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(200_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(300_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(450_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(550_000L, ConditionGrade.B, FunctionalStatus.WORKING, false),
                obs(550_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            linearCfg);
    printValuation("Konica C35 family (n=6, LINEAR)", konica);
    assertThat(konica.q1Vnd()).isEqualTo(225_000L);
    assertThat(konica.q2MedianVnd()).isEqualTo(375_000L);
    assertThat(konica.q3Vnd()).isEqualTo(525_000L);
    assertThat(konica.iqrVnd()).isEqualTo(300_000L);
    assertThat(konica.upperSoftFenceVnd()).isEqualTo(975_000L);
    assertThat(konica.dispersionRatio()).isEqualByComparingTo(new BigDecimal("0.8000"));

    // 4. PARTS_OR_REPAIR (n=11: 200k x6, 400k, 500k, 600k, 750k, 1,800k)
    List<MarketPriceObservation> brokenCohort =
        List.of(
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(400_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(500_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(600_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(750_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false),
            obs(1_800_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false));

    StatisticalValuationResult brokenLinear =
        calculator.calculate(
            brokenCohort, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false, linearCfg);
    printValuation("PARTS_OR_REPAIR (n=11, LINEAR)", brokenLinear);
    assertThat(brokenLinear.q1Vnd()).isEqualTo(200_000L);
    assertThat(brokenLinear.q2MedianVnd()).isEqualTo(200_000L);
    assertThat(brokenLinear.q3Vnd()).isEqualTo(550_000L);
    assertThat(brokenLinear.iqrVnd()).isEqualTo(350_000L);
    assertThat(brokenLinear.lowerSoftFenceVnd()).isZero();
    assertThat(brokenLinear.upperSoftFenceVnd()).isEqualTo(1_075_000L);
    assertThat(brokenLinear.lowerExtremeFenceVnd()).isZero();
    assertThat(brokenLinear.upperExtremeFenceVnd()).isEqualTo(1_600_000L);
    assertThat(brokenLinear.dispersionRatio()).isEqualByComparingTo(new BigDecimal("1.7500"));
    assertThat(1_800_000L).isGreaterThan(brokenLinear.upperSoftFenceVnd());
    assertThat(1_800_000L).isGreaterThan(brokenLinear.upperExtremeFenceVnd());

    StatisticalValuationResult brokenNearest =
        calculator.calculate(
            brokenCohort, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false, nearestCfg);
    printValuation("PARTS_OR_REPAIR (n=11, NEAREST_RANK)", brokenNearest);
    assertThat(brokenNearest.q1Vnd()).isEqualTo(200_000L);
    assertThat(brokenNearest.q2MedianVnd()).isEqualTo(200_000L);
    assertThat(brokenNearest.q3Vnd()).isEqualTo(600_000L);
    assertThat(brokenNearest.iqrVnd()).isEqualTo(400_000L);
    assertThat(brokenNearest.upperSoftFenceVnd()).isEqualTo(1_200_000L);

    // 5. Single-point (n=1, Canon Rebel G 150k): Q2=150,000, Q1/Q3/IQR/fences/dispersion=null
    StatisticalValuationResult singlePoint =
        calculator.calculate(
            List.of(obs(150_000L, null, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            linearCfg);
    printValuation("Canon Rebel G single-point (n=1, LINEAR)", singlePoint);
    assertThat(singlePoint.q2MedianVnd()).isEqualTo(150_000L);
    assertThat(singlePoint.q1Vnd()).isNull();
    assertThat(singlePoint.q3Vnd()).isNull();
    assertThat(singlePoint.iqrVnd()).isNull();
    assertThat(singlePoint.lowerSoftFenceVnd()).isNull();
    assertThat(singlePoint.upperSoftFenceVnd()).isNull();
    assertThat(singlePoint.lowerExtremeFenceVnd()).isNull();
    assertThat(singlePoint.upperExtremeFenceVnd()).isNull();
    assertThat(singlePoint.dispersionRatio()).isNull();
    assertThat(singlePoint.suggestedPriceVnd()).isEqualTo(150_000L);
  }

  @Test
  @DisplayName("TC-RPE-PA-A4-01 Phase A V4 Benchmark: Scale-first CLA 400k, cosmetic no double-penalty, zero floor & PR-04")
  void tcRpePaA401_phaseAV4Benchmark_algo4ExactChecks() {
    ReferencePriceConfig defaultCfg = configWith(QuantileMethod.LINEAR_INTERPOLATION);

    // 1. Scale FIRST, CLA 400,000 SECOND: Grade C (0.70), WORKING, opticalDefect=true, 700,000 -> Grade A clean = 1,400,000
    StatisticalValuationResult claOrder =
        calculator.calculate(
            List.of(obs(700_000L, ConditionGrade.C, FunctionalStatus.WORKING, true)),
            ConditionGrade.A,
            FunctionalStatus.WORKING,
            false,
            defaultCfg);
    System.out.printf(
        "[AUDIT-A4] scaleFirstClaSecond (700k C+opt -> A clean) -> suggested=%d, pr04=%s%n",
        claOrder.suggestedPriceVnd(), claOrder.partsOrRepairGuardrailTriggered());
    assertThat(claOrder.suggestedPriceVnd()).isEqualTo(1_400_000L);
    assertThat(claOrder.partsOrRepairGuardrailTriggered()).isFalse();

    // 2. No cosmetic double-penalty: Grade B with COSMETIC_CONDITION=DEFECTIVE and functional checks OK -> WORKING
    ConditionReport gradeB = new ConditionReport();
    gradeB.setOverallGrade(ConditionGrade.B);
    ConditionValuationProfile cosmeticProfile =
        profileExtractor.extract(
            gradeB,
            List.of(
                check(ConditionCheckCode.COSMETIC_CONDITION, ConditionCheckResult.DEFECTIVE),
                check(ConditionCheckCode.SHUTTER, ConditionCheckResult.PASS),
                check(ConditionCheckCode.LIGHT_METERING, ConditionCheckResult.PASS),
                check(ConditionCheckCode.APERTURE, ConditionCheckResult.PASS)));
    System.out.printf(
        "[AUDIT-A4] cosmeticNoDoublePenalty (Grade B, COSMETIC=DEFECTIVE, func=OK) -> grade=%s, func=%s, opt=%s%n",
        cosmeticProfile.overallGrade(),
        cosmeticProfile.functionalStatus(),
        cosmeticProfile.hasOpticalDefect());
    assertThat(cosmeticProfile.overallGrade()).isEqualTo(ConditionGrade.B);
    assertThat(cosmeticProfile.functionalStatus()).isEqualTo(FunctionalStatus.WORKING);
    assertThat(cosmeticProfile.hasOpticalDefect()).isFalse();

    // 3. Zero floor: 375,000 - 600,000 -> 0 VND (and default 375,000 - 400,000 -> 0 VND)
    ReferencePriceConfig cfg600k = configWithOpticalOffset(600_000L);
    StatisticalValuationResult zeroFloor600k =
        calculator.calculate(
            List.of(obs(375_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            true,
            cfg600k);
    StatisticalValuationResult zeroFloor400k =
        calculator.calculate(
            List.of(obs(375_000L, ConditionGrade.B, FunctionalStatus.WORKING, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            true,
            defaultCfg);
    System.out.printf(
        "[AUDIT-A4] zeroFloor (375k - 600k) -> suggested=%d; (375k - 400k) -> suggested=%d%n",
        zeroFloor600k.suggestedPriceVnd(), zeroFloor400k.suggestedPriceVnd());
    assertThat(zeroFloor600k.suggestedPriceVnd()).isZero();
    assertThat(zeroFloor400k.suggestedPriceVnd()).isZero();

    // 4. Hard guardrail PR-04: PARTS_OR_REPAIR (200k) NEVER extrapolated upward into WORKING target
    StatisticalValuationResult pr04Guard =
        calculator.calculate(
            List.of(obs(200_000L, ConditionGrade.D, FunctionalStatus.PARTS_OR_REPAIR, false)),
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            defaultCfg);
    System.out.printf(
        "[AUDIT-A4] pr04Guard (200k PARTS_OR_REPAIR -> WORKING) -> suggested=%s, pr04=%s%n",
        pr04Guard.suggestedPriceVnd(), pr04Guard.partsOrRepairGuardrailTriggered());
    assertThat(pr04Guard.suggestedPriceVnd()).isNull();
    assertThat(pr04Guard.partsOrRepairGuardrailTriggered()).isTrue();
  }

  private static void printValuation(String label, StatisticalValuationResult r) {
    System.out.printf(
        "[AUDIT-A3] %s -> Q1=%s, Q2=%s, Q3=%s, IQR=%s, L_soft=%s, U_soft=%s, L_ext=%s, U_ext=%s, D=%s, suggested=%s%n",
        label,
        r.q1Vnd(),
        r.q2MedianVnd(),
        r.q3Vnd(),
        r.iqrVnd(),
        r.lowerSoftFenceVnd(),
        r.upperSoftFenceVnd(),
        r.lowerExtremeFenceVnd(),
        r.upperExtremeFenceVnd(),
        r.dispersionRatio(),
        r.suggestedPriceVnd());
  }

  private static ReferencePriceConfig configWithOpticalOffset(long opticalOffsetVnd) {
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
        QuantileMethod.LINEAR_INTERPOLATION,
        p.getGradeFactorA(),
        p.getGradeFactorB(),
        p.getGradeFactorC(),
        p.getGradeFactorD(),
        p.getFuncFactorWorking(),
        p.getFuncFactorMinorIssue(),
        p.getFuncFactorPartsOrRepair(),
        opticalOffsetVnd,
        p.getStaleObservationDays());
  }

  private static ConditionReportCheck check(
      ConditionCheckCode code, ConditionCheckResult result) {
    ConditionReportCheck c = new ConditionReportCheck();
    c.setId(new ConditionReportCheckId(1L, code));
    c.setResult(result);
    return c;
  }

  private static MarketPriceObservation obs(
      long priceVnd, ConditionGrade grade, FunctionalStatus func, boolean opticalDefect) {
    MarketPriceObservation o = new MarketPriceObservation();
    o.setObservedPriceVnd(priceVnd);
    o.setConditionGrade(grade);
    o.setFunctionalStatus(func);
    o.setHasOpticalDefect(opticalDefect);
    return o;
  }

  private static ReferencePriceConfig configWith(QuantileMethod method) {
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
        method,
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
