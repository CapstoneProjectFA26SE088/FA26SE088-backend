package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Layer 4A (V4 Algo 5): Tính điểm tin cậy tổng hợp {@code S_conf} chuẩn hóa theo trọng số động và
 * phân hạng {@code LOW / MEDIUM / HIGH}.
 */
public interface ConfidenceScoreCalculator {

  /** Kết quả tính điểm tin cậy và tuổi trung vị tập quan sát. */
  record ConfidenceScoreResult(
      BigDecimal sampleScore,
      BigDecimal matchScore,
      BigDecimal conditionScore,
      BigDecimal recencyScore,
      BigDecimal confidenceScore,
      ConfidenceTier confidenceTier,
      Long medianObservationAgeDays) {}

  /** Tính toán điểm tin cậy tổng hợp theo V4 Algo 5. */
  ConfidenceScoreResult calculate(
      List<MarketPriceObservation> uniqueObservations,
      MatchLevel matchLevel,
      PriceSpaceType priceSpace,
      ReferencePriceConfig config,
      Instant now);
}
