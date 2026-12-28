package com.fa26se088.filmlink.entity.marketplace.pricing.enums;

import java.math.BigDecimal;
import lombok.Getter;

/** Mức độ khớp sản phẩm 3 tầng (Layer 2) và điểm S_match tương ứng (Algo 5). */
@Getter
public enum MatchLevel {
  EXACT_MODEL(new BigDecimal("1.00")),
  COMPARABLE_VARIANT(new BigDecimal("0.70")),
  FALLBACK_CATEGORY(new BigDecimal("0.30")),
  NONE(BigDecimal.ZERO);

  private final BigDecimal matchScore;

  MatchLevel(BigDecimal matchScore) {
    this.matchScore = matchScore;
  }
}
