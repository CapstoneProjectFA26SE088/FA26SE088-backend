package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckCode;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckResult;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Bộ trích xuất hồ sơ định giá từ biên bản kiểm định ({@link ConditionReport} và {@link
 * ConditionReportCheck}) dùng chung cho Reference Price Engine (Algo 4) và Internal Data Flywheel.
 *
 * <p>Quy tắc tránh trừ kép (Wave 2): loại trừ {@code COSMETIC_CONDITION} khi suy ra {@link
 * FunctionalStatus#MINOR_ISSUE} vì hao mòn ngoại hình đã phản ánh trong {@code Factor(Grade)}; chỉ
 * các lỗi quang học ({@code FUNGUS}, {@code HAZE}, {@code SCRATCHES}) mới bật cờ {@code
 * hasOpticalDefect} áp dụng {@code Delta_opt}.
 */
@Component
public class ConditionReportValuationProfileExtractor {

  /** Các hạng mục kiểm định lỗi quang học/kính ống kính (áp dụng Delta_opt CLA, Algo 4). */
  private static final Set<ConditionCheckCode> OPTICAL_DEFECT_CODES =
      EnumSet.of(
          ConditionCheckCode.FUNGUS, ConditionCheckCode.HAZE, ConditionCheckCode.SCRATCHES);

  /** Các hạng mục cơ-điện cốt lõi; khi DEFECTIVE kèm hạng D sẽ suy ra PARTS_OR_REPAIR. */
  private static final Set<ConditionCheckCode> CRITICAL_FUNCTIONAL_CODES =
      EnumSet.of(
          ConditionCheckCode.SHUTTER,
          ConditionCheckCode.APERTURE,
          ConditionCheckCode.FOCUS_RING,
          ConditionCheckCode.MIRROR,
          ConditionCheckCode.FUNCTIONALITY);

  /**
   * Các hạng mục chức năng phi-thẩm mỹ; loại trừ {@code COSMETIC_CONDITION} (đã phản ánh trong
   * {@code Factor(Grade)}) và các hạng mục quang học (đã phản ánh trong {@code Delta_opt}).
   */
  private static final Set<ConditionCheckCode> NON_COSMETIC_FUNCTIONAL_CODES =
      EnumSet.of(
          ConditionCheckCode.SHUTTER,
          ConditionCheckCode.LIGHT_METERING,
          ConditionCheckCode.MIRROR,
          ConditionCheckCode.BATTERY_COMPARTMENT,
          ConditionCheckCode.LIGHT_SEALS,
          ConditionCheckCode.FRAME_COUNTER,
          ConditionCheckCode.APERTURE,
          ConditionCheckCode.FOCUS_RING,
          ConditionCheckCode.MOUNT,
          ConditionCheckCode.FUNCTIONALITY,
          ConditionCheckCode.COMPATIBILITY_MOUNT,
          ConditionCheckCode.EXPIRY_DATE,
          ConditionCheckCode.STORAGE_CONDITIONS,
          ConditionCheckCode.FACTORY_SEAL);

  /** Hồ sơ định giá rút gọn từ biên bản kiểm định thiết bị. */
  public record ConditionValuationProfile(
      ConditionGrade overallGrade, FunctionalStatus functionalStatus, boolean hasOpticalDefect) {}

  /**
   * Suy ra bộ {@code (overallGrade, functionalStatus, hasOpticalDefect)} từ biên bản kiểm định và
   * danh sách hạng mục kiểm tra. Nếu {@code report == null}, trả về hồ sơ mặc định ({@code null},
   * {@link FunctionalStatus#WORKING}, {@code false}).
   */
  public ConditionValuationProfile extract(
      ConditionReport report, List<ConditionReportCheck> checks) {
    if (report == null) {
      return new ConditionValuationProfile(null, FunctionalStatus.WORKING, false);
    }
    List<ConditionReportCheck> safeChecks = checks == null ? List.of() : checks;
    boolean hasOpticalDefect = deriveOpticalDefect(safeChecks);
    FunctionalStatus functionalStatus =
        deriveFunctionalStatus(report.getOverallGrade(), safeChecks);
    return new ConditionValuationProfile(
        report.getOverallGrade(), functionalStatus, hasOpticalDefect);
  }

  private boolean deriveOpticalDefect(List<ConditionReportCheck> checks) {
    for (ConditionReportCheck check : checks) {
      if (check.getResult() == ConditionCheckResult.DEFECTIVE
          && check.getId() != null
          && OPTICAL_DEFECT_CODES.contains(check.getId().getCheckCode())) {
        return true;
      }
    }
    return false;
  }

  private FunctionalStatus deriveFunctionalStatus(
      ConditionGrade overallGrade, List<ConditionReportCheck> checks) {
    boolean hasCriticalFunctionalDefect = false;
    boolean hasNonCosmeticFunctionalDefect = false;

    for (ConditionReportCheck check : checks) {
      if (check.getResult() != ConditionCheckResult.DEFECTIVE || check.getId() == null) {
        continue;
      }
      ConditionCheckCode code = check.getId().getCheckCode();
      if (CRITICAL_FUNCTIONAL_CODES.contains(code)) {
        hasCriticalFunctionalDefect = true;
      }
      if (NON_COSMETIC_FUNCTIONAL_CODES.contains(code)) {
        hasNonCosmeticFunctionalDefect = true;
      }
    }

    if (overallGrade == ConditionGrade.D && hasCriticalFunctionalDefect) {
      return FunctionalStatus.PARTS_OR_REPAIR;
    }
    if (hasNonCosmeticFunctionalDefect) {
      return FunctionalStatus.MINOR_ISSUE;
    }
    return FunctionalStatus.WORKING;
  }
}
