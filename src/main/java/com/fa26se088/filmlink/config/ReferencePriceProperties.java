package com.fa26se088.filmlink.config;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.QuantileMethod;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình mặc định khởi động lạnh [C] cho FilmLink Reference Price Engine (V4.0).
 *
 * <p>Giá trị runtime ưu tiên đọc từ bảng {@code system_parameters} qua {@code
 * ReferencePriceConfigResolver}; các thuộc tính dưới đây là giá trị fallback mặc định.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "filmlink.pricing")
public class ReferencePriceProperties {

  private String engineVersion = "V4.0";

  // Algo 5: Confidence weights & parameters [C]
  private BigDecimal confWeightSample = new BigDecimal("0.35");
  private BigDecimal confWeightMatch = new BigDecimal("0.25");
  private BigDecimal confWeightCondition = new BigDecimal("0.25");
  private BigDecimal confWeightRecency = new BigDecimal("0.15");
  private int confNTarget = 20;
  private int confHalfLifeDays = 180;
  private BigDecimal confGammaAsk = new BigDecimal("0.50");
  private BigDecimal confTierMediumMin = new BigDecimal("0.55");
  private BigDecimal confTierHighMin = new BigDecimal("0.75");

  // Algo 2: Pre-IQR deduplication & PR-08 spam detection [C]
  private int dedupWindowDays = 30;
  private BigDecimal dedupSpamRatioThreshold = new BigDecimal("0.50");

  // Algo 3: Quantiles, Tukey fences & dispersion [B]/[C]
  private BigDecimal tukeyKSoft = new BigDecimal("1.50");
  private BigDecimal tukeyKExtreme = new BigDecimal("3.00");
  private BigDecimal dispersionHighThreshold = new BigDecimal("0.50");
  private QuantileMethod quantileMethod = QuantileMethod.LINEAR_INTERPOLATION;

  // Algo 4: Condition grade factors, functional multipliers & optical CLA offset [C]
  private BigDecimal gradeFactorA = new BigDecimal("1.00");
  private BigDecimal gradeFactorB = new BigDecimal("0.85");
  private BigDecimal gradeFactorC = new BigDecimal("0.70");
  private BigDecimal gradeFactorD = new BigDecimal("0.50");
  private BigDecimal funcFactorWorking = new BigDecimal("1.00");
  private BigDecimal funcFactorMinorIssue = new BigDecimal("0.85");
  private BigDecimal funcFactorPartsOrRepair = new BigDecimal("0.45");
  private long opticalClaOffsetVnd = 400_000L;

  // Algo 6: Staleness threshold [C]
  private int staleObservationDays = 180;
}
