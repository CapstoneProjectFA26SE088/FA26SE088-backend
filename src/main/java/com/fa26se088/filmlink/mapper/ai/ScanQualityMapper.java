package com.fa26se088.filmlink.mapper.ai;

import com.fa26se088.filmlink.dto.ai.response.ScanQualityFrameResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityStatus;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.entity.ai.ScanQualityAssessment;
import org.springframework.stereotype.Component;

/** Chuyển {@link ScanQualityAssessment} sang DTO (UC57). */
@Component
public class ScanQualityMapper {

  /** @param assessment {@code null} khi ảnh chưa được chấm → {@code PENDING} */
  public ScanQualityFrameResponse toFrame(
      ScanFileRefResponse scan, ScanQualityAssessment assessment) {
    if (assessment == null) {
      return new ScanQualityFrameResponse(
          scan.id(),
          scan.frameNumber(),
          scan.widthPx(),
          scan.heightPx(),
          ScanQualityStatus.PENDING,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }
    return new ScanQualityFrameResponse(
        scan.id(),
        scan.frameNumber(),
        scan.widthPx(),
        scan.heightPx(),
        ScanQualityStatus.ASSESSED,
        assessment.getSharpnessScore(),
        assessment.isBlurry(),
        assessment.getExposureAssessment(),
        assessment.isResolutionSufficient(),
        assessment.isWarning(),
        assessment.getAssessedAt(),
        assessment.getLumaStdDev(),
        assessment.isLowDetail(),
        assessment.getLlmVerdict(),
        assessment.getLlmReason(),
        assessment.isEffectiveWarning());
  }
}
