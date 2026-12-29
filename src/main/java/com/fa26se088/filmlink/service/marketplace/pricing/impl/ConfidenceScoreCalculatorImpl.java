package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.service.marketplace.pricing.ConfidenceScoreCalculator;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 4A (V4 Algo 5):
 *
 * <ul>
 *   <li>Chuẩn hóa trọng số {@code nw_k = w_k / sum(w)}.
 *   <li>{@code S_sample = min(1, n_unique / N_target)}.
 *   <li>{@code S_match = 1.0 / 0.7 / 0.3 / 0.0}.
 *   <li>{@code S_condition = avg(1.0 | 0.5 | 0.10)}.
 *   <li>{@code S_recency = avg(exp(-ln(2) * deltaDays / T_half) * gammaSource)}.
 *   <li>Phân hạng {@code LOW} khi {@code n_unique < 3 || S_conf < mediumMin}, {@code MEDIUM} khi
 *       {@code [mediumMin, highMin)}, {@code HIGH} khi {@code >= highMin}.
 * </ul>
 */
@Component
public class ConfidenceScoreCalculatorImpl implements ConfidenceScoreCalculator {

  private static final int MIN_SAMPLES_FOR_MEDIUM_OR_HIGH = 3;
  private static final int INTERMEDIATE_SCALE = 8;
  private static final int SCORE_SCALE = 4;
  private static final BigDecimal COND_ELIGIBLE_WITH_GRADE = new BigDecimal("1.00");
  private static final BigDecimal COND_GRADE_ONLY = new BigDecimal("0.50");
  private static final BigDecimal COND_MISSING_GRADE = new BigDecimal("0.10");
  private static final double LN_2 = Math.log(2.0);
  private static final double SECONDS_PER_DAY = 86_400.0;

  @Override
  public ConfidenceScoreResult calculate(
      List<MarketPriceObservation> uniqueObservations,
      MatchLevel matchLevel,
      PriceSpaceType priceSpace,
      ReferencePriceConfig config,
      Instant now) {
    int nUnique = uniqueObservations == null ? 0 : uniqueObservations.size();
    BigDecimal sMatch = matchLevel != null ? matchLevel.getMatchScore() : BigDecimal.ZERO;

    if (nUnique == 0) {
      return new ConfidenceScoreResult(
          BigDecimal.ZERO.setScale(SCORE_SCALE),
          sMatch.setScale(SCORE_SCALE, RoundingMode.HALF_UP),
          BigDecimal.ZERO.setScale(SCORE_SCALE),
          BigDecimal.ZERO.setScale(SCORE_SCALE),
          BigDecimal.ZERO.setScale(SCORE_SCALE),
          ConfidenceTier.LOW,
          null);
    }

    // 1. S_sample = min(1, n_unique / N_target)
    BigDecimal nTarget = BigDecimal.valueOf(Math.max(1, config.confNTarget()));
    BigDecimal sSample =
        BigDecimal.valueOf(nUnique)
            .divide(nTarget, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
            .min(BigDecimal.ONE);

    // 2. S_condition & S_recency
    BigDecimal condSum = BigDecimal.ZERO;
    BigDecimal recencySum = BigDecimal.ZERO;
    BigDecimal gammaSource =
        priceSpace == PriceSpaceType.SOLD_TRANSACTION ? BigDecimal.ONE : config.confGammaAsk();
    double halfLifeDays = Math.max(1, config.confHalfLifeDays());
    List<Long> ageDaysList = new ArrayList<>(nUnique);

    for (MarketPriceObservation obs : uniqueObservations) {
      condSum = condSum.add(conditionQuality(obs));

      double deltaDays = 0.0;
      if (obs.getObservedAt() != null && now != null) {
        long seconds = Math.max(0L, Duration.between(obs.getObservedAt(), now).getSeconds());
        deltaDays = seconds / SECONDS_PER_DAY;
      }
      ageDaysList.add((long) Math.floor(deltaDays));

      double decayDouble = Math.exp(-LN_2 * deltaDays / halfLifeDays);
      BigDecimal decayed = BigDecimal.valueOf(decayDouble).multiply(gammaSource);
      recencySum = recencySum.add(decayed);
    }

    BigDecimal countDec = BigDecimal.valueOf(nUnique);
    BigDecimal sCondition = condSum.divide(countDec, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    BigDecimal sRecency = recencySum.divide(countDec, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

    // 3. Normalize weights nw_k = w_k / sum(w)
    BigDecimal w1 = config.confWeightSample();
    BigDecimal w2 = config.confWeightMatch();
    BigDecimal w3 = config.confWeightCondition();
    BigDecimal w4 = config.confWeightRecency();
    BigDecimal sumW = w1.add(w2).add(w3).add(w4);

    BigDecimal nw1 = w1.divide(sumW, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    BigDecimal nw2 = w2.divide(sumW, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    BigDecimal nw3 = w3.divide(sumW, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
    BigDecimal nw4 = w4.divide(sumW, INTERMEDIATE_SCALE, RoundingMode.HALF_UP);

    BigDecimal rawConf =
        nw1.multiply(sSample)
            .add(nw2.multiply(sMatch))
            .add(nw3.multiply(sCondition))
            .add(nw4.multiply(sRecency));
    BigDecimal sConf =
        rawConf
            .max(BigDecimal.ZERO)
            .min(BigDecimal.ONE)
            .setScale(SCORE_SCALE, RoundingMode.HALF_UP);

    ConfidenceTier tier;
    if (nUnique < MIN_SAMPLES_FOR_MEDIUM_OR_HIGH
        || sConf.compareTo(config.confTierMediumMin()) < 0) {
      tier = ConfidenceTier.LOW;
    } else if (sConf.compareTo(config.confTierHighMin()) < 0) {
      tier = ConfidenceTier.MEDIUM;
    } else {
      tier = ConfidenceTier.HIGH;
    }

    Collections.sort(ageDaysList);
    long medianAgeDays = computeMedianAgeDays(ageDaysList);

    return new ConfidenceScoreResult(
        sSample.setScale(SCORE_SCALE, RoundingMode.HALF_UP),
        sMatch.setScale(SCORE_SCALE, RoundingMode.HALF_UP),
        sCondition.setScale(SCORE_SCALE, RoundingMode.HALF_UP),
        sRecency.setScale(SCORE_SCALE, RoundingMode.HALF_UP),
        sConf,
        tier,
        medianAgeDays);
  }

  private long computeMedianAgeDays(List<Long> sortedAsc) {
    int size = sortedAsc.size();
    int mid = size / 2;
    if (size % 2 == 1) {
      return sortedAsc.get(mid);
    }
    return BigDecimal.valueOf(sortedAsc.get(mid - 1) + sortedAsc.get(mid))
        .divide(BigDecimal.valueOf(2), 0, RoundingMode.HALF_UP)
        .longValue();
  }

  private BigDecimal conditionQuality(MarketPriceObservation obs) {
    if (obs.getConditionGrade() == null) {
      return COND_MISSING_GRADE;
    }
    if (obs.getEligibility() == ObservationEligibility.ELIGIBLE) {
      return COND_ELIGIBLE_WITH_GRADE;
    }
    return COND_GRADE_ONLY;
  }
}
