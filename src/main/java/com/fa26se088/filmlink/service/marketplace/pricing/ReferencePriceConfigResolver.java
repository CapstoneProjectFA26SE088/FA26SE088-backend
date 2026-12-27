package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.QuantileMethod;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Bộ phân giải cấu hình động cho Reference Price Engine (V4.0).
 *
 * <p>Tuân thủ quy tắc R4: chỉ đọc {@code system_parameters} thông qua {@link
 * SystemParameterService} của domain masterdata, không inject trực tiếp repository. Nếu tham số
 * chưa được seed hoặc lỗi định dạng, tự động fallback về {@link ReferencePriceProperties}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReferencePriceConfigResolver {

  private final SystemParameterService systemParameterService;
  private final ReferencePriceProperties properties;

  /** Trả về bản chụp bất biến {@link ReferencePriceConfig} tại thời điểm gọi. */
  public ReferencePriceConfig resolve() {
    return new ReferencePriceConfig(
        properties.getEngineVersion(),
        decimalOrDefault(
            SystemParameterKey.RPE_CONF_WEIGHT_SAMPLE, properties.getConfWeightSample()),
        decimalOrDefault(SystemParameterKey.RPE_CONF_WEIGHT_MATCH, properties.getConfWeightMatch()),
        decimalOrDefault(
            SystemParameterKey.RPE_CONF_WEIGHT_CONDITION, properties.getConfWeightCondition()),
        decimalOrDefault(
            SystemParameterKey.RPE_CONF_WEIGHT_RECENCY, properties.getConfWeightRecency()),
        intOrDefault(SystemParameterKey.RPE_CONF_N_TARGET, properties.getConfNTarget()),
        intOrDefault(SystemParameterKey.RPE_CONF_HALF_LIFE_DAYS, properties.getConfHalfLifeDays()),
        decimalOrDefault(SystemParameterKey.RPE_CONF_GAMMA_ASK, properties.getConfGammaAsk()),
        decimalOrDefault(
            SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN, properties.getConfTierMediumMin()),
        decimalOrDefault(
            SystemParameterKey.RPE_CONF_TIER_HIGH_MIN, properties.getConfTierHighMin()),
        intOrDefault(SystemParameterKey.RPE_DEDUP_WINDOW_DAYS, properties.getDedupWindowDays()),
        decimalOrDefault(
            SystemParameterKey.RPE_DEDUP_SPAM_RATIO_THRESHOLD,
            properties.getDedupSpamRatioThreshold()),
        decimalOrDefault(SystemParameterKey.RPE_TUKEY_K_SOFT, properties.getTukeyKSoft()),
        decimalOrDefault(SystemParameterKey.RPE_TUKEY_K_EXTREME, properties.getTukeyKExtreme()),
        decimalOrDefault(
            SystemParameterKey.RPE_DISPERSION_HIGH_THRESHOLD,
            properties.getDispersionHighThreshold()),
        quantileMethodOrDefault(
            SystemParameterKey.RPE_QUANTILE_METHOD, properties.getQuantileMethod()),
        decimalOrDefault(SystemParameterKey.RPE_GRADE_FACTOR_A, properties.getGradeFactorA()),
        decimalOrDefault(SystemParameterKey.RPE_GRADE_FACTOR_B, properties.getGradeFactorB()),
        decimalOrDefault(SystemParameterKey.RPE_GRADE_FACTOR_C, properties.getGradeFactorC()),
        decimalOrDefault(SystemParameterKey.RPE_GRADE_FACTOR_D, properties.getGradeFactorD()),
        properties.getFuncFactorWorking(),
        properties.getFuncFactorMinorIssue(),
        properties.getFuncFactorPartsOrRepair(),
        intOrDefault(
            SystemParameterKey.RPE_OPTICAL_CLA_OFFSET_VND,
            (int) properties.getOpticalClaOffsetVnd()),
        intOrDefault(
            SystemParameterKey.RPE_STALE_OBSERVATION_DAYS, properties.getStaleObservationDays()));
  }

  private BigDecimal decimalOrDefault(SystemParameterKey key, BigDecimal fallback) {
    try {
      BigDecimal value = systemParameterService.getDecimal(key);
      return value != null ? value : fallback;
    } catch (BusinessException ex) {
      log.debug("Fallback {} to default {}: {}", key, fallback, ex.getMessage());
      return fallback;
    }
  }

  private int intOrDefault(SystemParameterKey key, int fallback) {
    try {
      Integer value = systemParameterService.getInteger(key);
      return value != null ? value : fallback;
    } catch (BusinessException ex) {
      log.debug("Fallback {} to default {}: {}", key, fallback, ex.getMessage());
      return fallback;
    }
  }

  private QuantileMethod quantileMethodOrDefault(SystemParameterKey key, QuantileMethod fallback) {
    try {
      String raw = systemParameterService.getString(key);
      if (raw == null || raw.isBlank()) {
        return fallback;
      }
      return QuantileMethod.valueOf(raw.trim());
    } catch (BusinessException | IllegalArgumentException ex) {
      log.debug("Fallback {} to default {}: {}", key, fallback, ex.getMessage());
      return fallback;
    }
  }
}
