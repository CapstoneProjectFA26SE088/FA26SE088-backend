package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.QuantileMethod;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bản chụp bất biến của toàn bộ tham số Reference Price Engine tại thời điểm tính toán snapshot.
 * Được serialize lưu vào cột {@code reference_price_snapshots.config_snapshot} (JSONB).
 */
public record ReferencePriceConfig(
    String engineVersion,
    BigDecimal confWeightSample,
    BigDecimal confWeightMatch,
    BigDecimal confWeightCondition,
    BigDecimal confWeightRecency,
    int confNTarget,
    int confHalfLifeDays,
    BigDecimal confGammaAsk,
    BigDecimal confTierMediumMin,
    BigDecimal confTierHighMin,
    int dedupWindowDays,
    BigDecimal dedupSpamRatioThreshold,
    BigDecimal tukeyKSoft,
    BigDecimal tukeyKExtreme,
    BigDecimal dispersionHighThreshold,
    QuantileMethod quantileMethod,
    BigDecimal gradeFactorA,
    BigDecimal gradeFactorB,
    BigDecimal gradeFactorC,
    BigDecimal gradeFactorD,
    BigDecimal funcFactorWorking,
    BigDecimal funcFactorMinorIssue,
    BigDecimal funcFactorPartsOrRepair,
    long opticalClaOffsetVnd,
    int staleObservationDays) {

  /** Trả về hệ số điều chỉnh {@code Factor(grade)} (Algo 4). */
  public BigDecimal gradeFactor(ConditionGrade grade) {
    if (grade == null) {
      return gradeFactorB;
    }
    return switch (grade) {
      case A -> gradeFactorA;
      case B -> gradeFactorB;
      case C -> gradeFactorC;
      case D -> gradeFactorD;
    };
  }

  /** Trả về hệ số hoạt động cơ-điện {@code I_func(status)} (Algo 4). */
  public BigDecimal functionalFactor(FunctionalStatus status) {
    if (status == null) {
      return funcFactorWorking;
    }
    return switch (status) {
      case WORKING -> funcFactorWorking;
      case MINOR_ISSUE -> funcFactorMinorIssue;
      case PARTS_OR_REPAIR -> funcFactorPartsOrRepair;
    };
  }

  /** Chuyển đổi cấu hình thành Map có thứ tự ổn định để lưu cột {@code config_snapshot} JSONB. */
  public Map<String, Object> toSnapshotMap() {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("engineVersion", engineVersion);
    map.put("confWeightSample", confWeightSample);
    map.put("confWeightMatch", confWeightMatch);
    map.put("confWeightCondition", confWeightCondition);
    map.put("confWeightRecency", confWeightRecency);
    map.put("confNTarget", confNTarget);
    map.put("confHalfLifeDays", confHalfLifeDays);
    map.put("confGammaAsk", confGammaAsk);
    map.put("confTierMediumMin", confTierMediumMin);
    map.put("confTierHighMin", confTierHighMin);
    map.put("dedupWindowDays", dedupWindowDays);
    map.put("dedupSpamRatioThreshold", dedupSpamRatioThreshold);
    map.put("tukeyKSoft", tukeyKSoft);
    map.put("tukeyKExtreme", tukeyKExtreme);
    map.put("dispersionHighThreshold", dispersionHighThreshold);
    map.put("quantileMethod", quantileMethod.name());
    map.put("gradeFactorA", gradeFactorA);
    map.put("gradeFactorB", gradeFactorB);
    map.put("gradeFactorC", gradeFactorC);
    map.put("gradeFactorD", gradeFactorD);
    map.put("funcFactorWorking", funcFactorWorking);
    map.put("funcFactorMinorIssue", funcFactorMinorIssue);
    map.put("funcFactorPartsOrRepair", funcFactorPartsOrRepair);
    map.put("opticalClaOffsetVnd", opticalClaOffsetVnd);
    map.put("staleObservationDays", staleObservationDays);
    return map;
  }
}
