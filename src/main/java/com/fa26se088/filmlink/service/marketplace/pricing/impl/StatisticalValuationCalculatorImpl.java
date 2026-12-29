package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.QuantileMethod;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import com.fa26se088.filmlink.service.marketplace.pricing.StatisticalValuationCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 3A &amp; 3B (V4 Algo 3 &amp; Algo 4): hoàn toàn sử dụng {@link BigDecimal} với
 * {@link RoundingMode#HALF_UP}.
 *
 * <p>Thứ tự điều chỉnh tình trạng bắt buộc (Algo 4): nhân hệ số tỷ lệ {@code (Factor(c*)/Factor(c))
 * * (I_func(c*)/I_func(c))} TRƯỚC, sau đó mới trừ chênh lệch chi phí CLA quang học cố định {@code
 * Delta_opt} SAU. Không bao giờ ngoại suy ngược quan sát {@code PARTS_OR_REPAIR} lên thiết bị
 * {@code WORKING}/{@code MINOR_ISSUE} ({@code PR-04}).
 */
@Component
public class StatisticalValuationCalculatorImpl implements StatisticalValuationCalculator {

  private static final BigDecimal P25 = new BigDecimal("0.25");
  private static final BigDecimal P50 = new BigDecimal("0.50");
  private static final BigDecimal P75 = new BigDecimal("0.75");
  private static final int INTERMEDIATE_SCALE = 8;
  private static final int DISPERSION_SCALE = 4;

  @Override
  public StatisticalValuationResult calculate(
      List<MarketPriceObservation> uniqueObservations,
      ConditionGrade targetGrade,
      FunctionalStatus targetFunctionalStatus,
      boolean targetHasOpticalDefect,
      ReferencePriceConfig config) {
    if (uniqueObservations == null || uniqueObservations.isEmpty()) {
      boolean targetBroken = targetFunctionalStatus == FunctionalStatus.PARTS_OR_REPAIR;
      return new StatisticalValuationResult(
          null, null, null, null, null, null, null, null, null, null, targetBroken);
    }

    List<Long> sortedPrices =
        uniqueObservations.stream()
            .map(MarketPriceObservation::getObservedPriceVnd)
            .sorted()
            .toList();

    QuantileMethod method = config.quantileMethod();
    long q2 = computeQuantile(sortedPrices, P50, method);
    Long q1;
    Long q3;
    Long iqr;
    Long lowerSoft;
    Long upperSoft;
    Long lowerExtreme;
    Long upperExtreme;
    BigDecimal dispersionRatio;

    if (sortedPrices.size() == 1) {
      // Single-point cohort (n = 1): quartiles, IQR, Tukey fences, and dispersion are undefined.
      q1 = null;
      q3 = null;
      iqr = null;
      lowerSoft = null;
      upperSoft = null;
      lowerExtreme = null;
      upperExtreme = null;
      dispersionRatio = null;
    } else {
      long q1Val = computeQuantile(sortedPrices, P25, method);
      long q3Val = computeQuantile(sortedPrices, P75, method);
      long iqrVal = q3Val - q1Val;
      q1 = q1Val;
      q3 = q3Val;
      iqr = iqrVal;

      BigDecimal iqrDec = BigDecimal.valueOf(iqrVal);
      lowerSoft =
          Math.max(
              0L,
              BigDecimal.valueOf(q1Val)
                  .subtract(config.tukeyKSoft().multiply(iqrDec))
                  .setScale(0, RoundingMode.HALF_UP)
                  .longValue());
      upperSoft =
          BigDecimal.valueOf(q3Val)
              .add(config.tukeyKSoft().multiply(iqrDec))
              .setScale(0, RoundingMode.HALF_UP)
              .longValue();
      lowerExtreme =
          Math.max(
              0L,
              BigDecimal.valueOf(q1Val)
                  .subtract(config.tukeyKExtreme().multiply(iqrDec))
                  .setScale(0, RoundingMode.HALF_UP)
                  .longValue());
      upperExtreme =
          BigDecimal.valueOf(q3Val)
              .add(config.tukeyKExtreme().multiply(iqrDec))
              .setScale(0, RoundingMode.HALF_UP)
              .longValue();

      dispersionRatio =
          q2 > 0
              ? iqrDec.divide(BigDecimal.valueOf(q2), DISPERSION_SCALE, RoundingMode.HALF_UP)
              : null;
    }

    // Algo 4: Condition-Adjusted Suggested Price
    FunctionalStatus effectiveTargetFunc =
        targetFunctionalStatus != null ? targetFunctionalStatus : FunctionalStatus.WORKING;
    boolean partsOrRepairGuardrail = effectiveTargetFunc == FunctionalStatus.PARTS_OR_REPAIR;

    BigDecimal targetGradeFactor = config.gradeFactor(targetGrade);
    BigDecimal targetFuncFactor = config.functionalFactor(effectiveTargetFunc);
    long targetOpticalOffset = targetHasOpticalDefect ? config.opticalClaOffsetVnd() : 0L;

    List<Long> adjustedPrices = new ArrayList<>();
    for (MarketPriceObservation obs : uniqueObservations) {
      FunctionalStatus obsFunc =
          obs.getFunctionalStatus() != null
              ? obs.getFunctionalStatus()
              : FunctionalStatus.WORKING;

      // Hard Guardrail PR-04: NEVER extrapolate PARTS_OR_REPAIR upward into WORKING / MINOR_ISSUE
      if (obsFunc == FunctionalStatus.PARTS_OR_REPAIR
          && effectiveTargetFunc != FunctionalStatus.PARTS_OR_REPAIR) {
        partsOrRepairGuardrail = true;
        continue;
      }

      BigDecimal obsGradeFactor = config.gradeFactor(obs.getConditionGrade());
      BigDecimal obsFuncFactor = config.functionalFactor(obsFunc);

      BigDecimal gradeRatio =
          targetGradeFactor.divide(obsGradeFactor, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
      BigDecimal funcRatio =
          targetFuncFactor.divide(obsFuncFactor, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

      // Step 1: Scale FIRST
      BigDecimal scaled =
          BigDecimal.valueOf(obs.getObservedPriceVnd()).multiply(gradeRatio).multiply(funcRatio);

      // Step 2: Apply fixed optical CLA offset SECOND
      long obsOpticalOffset =
          Boolean.TRUE.equals(obs.getHasOpticalDefect()) ? config.opticalClaOffsetVnd() : 0L;
      long opticalDiff = targetOpticalOffset - obsOpticalOffset;
      long adjusted =
          Math.max(
              0L,
              scaled
                  .subtract(BigDecimal.valueOf(opticalDiff))
                  .setScale(0, RoundingMode.HALF_UP)
                  .longValue());
      adjustedPrices.add(adjusted);
    }

    Long suggestedPriceVnd = null;
    if (!adjustedPrices.isEmpty()) {
      Collections.sort(adjustedPrices);
      suggestedPriceVnd = computeQuantile(adjustedPrices, P50, method);
    }

    return new StatisticalValuationResult(
        q1,
        q2,
        q3,
        iqr,
        lowerSoft,
        upperSoft,
        lowerExtreme,
        upperExtreme,
        dispersionRatio,
        suggestedPriceVnd,
        partsOrRepairGuardrail);
  }

  private long computeQuantile(List<Long> sortedAsc, BigDecimal p, QuantileMethod method) {
    int n = sortedAsc.size();
    if (n == 1) {
      return sortedAsc.get(0);
    }
    if (method == QuantileMethod.NEAREST_RANK) {
      int rank = p.multiply(BigDecimal.valueOf(n)).setScale(0, RoundingMode.CEILING).intValue();
      int clampedIndex = Math.max(1, Math.min(n, rank)) - 1;
      return sortedAsc.get(clampedIndex);
    }

    // LINEAR_INTERPOLATION: h = p * (n - 1) + 1 (1-indexed)
    BigDecimal h = p.multiply(BigDecimal.valueOf(n - 1)).add(BigDecimal.ONE);
    int lowerRank = h.setScale(0, RoundingMode.FLOOR).intValue();
    int upperRank = h.setScale(0, RoundingMode.CEILING).intValue();
    BigDecimal fraction = h.subtract(BigDecimal.valueOf(lowerRank));

    BigDecimal lowerVal = BigDecimal.valueOf(sortedAsc.get(lowerRank - 1));
    BigDecimal upperVal = BigDecimal.valueOf(sortedAsc.get(upperRank - 1));
    return lowerVal
        .add(fraction.multiply(upperVal.subtract(lowerVal)))
        .setScale(0, RoundingMode.HALF_UP)
        .longValue();
  }
}
