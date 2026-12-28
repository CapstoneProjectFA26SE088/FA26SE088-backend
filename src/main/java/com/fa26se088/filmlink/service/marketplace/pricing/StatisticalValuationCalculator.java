package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import java.math.BigDecimal;
import java.util.List;

/**
 * Layer 3A &amp; 3B (V4 Algo 3 &amp; Algo 4): Tính phân vị (Q1/Q2/Q3), IQR, hàng rào Tukey mềm/cực
 * đoan, tỷ lệ phân tán và giá gợi ý điều chỉnh theo tình trạng thiết bị.
 */
public interface StatisticalValuationCalculator {

  /** Kết quả thống kê phân vị và giá gợi ý điều chỉnh tình trạng. */
  record StatisticalValuationResult(
      Long q1Vnd,
      Long q2MedianVnd,
      Long q3Vnd,
      Long iqrVnd,
      Long lowerSoftFenceVnd,
      Long upperSoftFenceVnd,
      Long lowerExtremeFenceVnd,
      Long upperExtremeFenceVnd,
      BigDecimal dispersionRatio,
      Long suggestedPriceVnd,
      boolean partsOrRepairGuardrailTriggered) {}

  /** Tính toán thống kê phân vị (Algo 3) và giá gợi ý điều chỉnh tình trạng (Algo 4). */
  StatisticalValuationResult calculate(
      List<MarketPriceObservation> uniqueObservations,
      ConditionGrade targetGrade,
      FunctionalStatus targetFunctionalStatus,
      boolean targetHasOpticalDefect,
      ReferencePriceConfig config);
}
