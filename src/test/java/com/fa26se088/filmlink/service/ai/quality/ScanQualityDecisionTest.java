package com.fa26se088.filmlink.service.ai.quality;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC57, BR-30: Func167 effectiveWarning (tham số: đủ độ phân giải, mờ, phơi sáng, kết quả LLM). */
class ScanQualityDecisionTest {

  @Test
  @DisplayName("Func167-UTCID01 effectiveWarning keeps the warning for low resolution even when DISMISSED")
  void resolutionOnly_dismissed() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                false, false, ExposureAssessment.CORRECT, ScanQualityLlmVerdict.DISMISSED))
        .isTrue();
  }

  @Test
  @DisplayName("Func167-UTCID02 effectiveWarning drops the warning for a DISMISSED blurry image")
  void blurry_dismissed() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                true, true, ExposureAssessment.CORRECT, ScanQualityLlmVerdict.DISMISSED))
        .isFalse();
  }

  @Test
  @DisplayName("Func167-UTCID03 effectiveWarning keeps the warning for an UNVERIFIED blurry image")
  void blurry_unverified() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                true, true, ExposureAssessment.CORRECT, ScanQualityLlmVerdict.UNVERIFIED))
        .isTrue();
  }

  @Test
  @DisplayName("Func167-UTCID04 effectiveWarning is false for an image without defects")
  void noDefect_notApplicable() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                true, false, ExposureAssessment.CORRECT, ScanQualityLlmVerdict.NOT_APPLICABLE))
        .isFalse();
  }

  @Test
  @DisplayName("Func167-UTCID05 effectiveWarning drops the warning for a DISMISSED exposure flag")
  void exposure_dismissed() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                true, false, ExposureAssessment.UNDEREXPOSED, ScanQualityLlmVerdict.DISMISSED))
        .isFalse();
  }

  @Test
  @DisplayName("Func167-UTCID06 effectiveWarning keeps the warning for a CONFIRMED exposure flag")
  void exposure_confirmed() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                true, false, ExposureAssessment.OVEREXPOSED, ScanQualityLlmVerdict.CONFIRMED))
        .isTrue();
  }

  @Test
  @DisplayName("Func167-UTCID07 effectiveWarning keeps low resolution when only the blur is DISMISSED")
  void blurryLowResolution_dismissed() {
    assertThat(
            ScanQualityDecision.effectiveWarning(
                false, true, ExposureAssessment.CORRECT, ScanQualityLlmVerdict.DISMISSED))
        .isTrue();
  }
}
