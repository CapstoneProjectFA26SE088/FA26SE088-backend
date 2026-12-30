package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;

/** UC57, BR-30: quy tắc kết hợp kết quả thuật toán với kết quả LLM xác nhận lại. Lớp thuần. */
public final class ScanQualityDecision {

  private ScanQualityDecision() {}

  /** Chỉ lỗi chủ quan (mờ, phơi sáng) được gửi LLM; độ phân giải là số đo khách quan. */
  public static boolean needsVerification(boolean blurry, ExposureAssessment exposure) {
    return blurry || exposure != ExposureAssessment.CORRECT;
  }

  /**
   * UC57, BR-30: cảnh báo cuối cùng, khớp {@code ck_scan_quality_assessments_effective}. Chỉ {@code
   * DISMISSED} gỡ được cờ mờ / phơi sáng; thiếu độ phân giải thì luôn cảnh báo.
   */
  public static boolean effectiveWarning(
      boolean resolutionSufficient,
      boolean blurry,
      ExposureAssessment exposure,
      ScanQualityLlmVerdict verdict) {
    return !resolutionSufficient
        || (needsVerification(blurry, exposure) && verdict != ScanQualityLlmVerdict.DISMISSED);
  }
}
