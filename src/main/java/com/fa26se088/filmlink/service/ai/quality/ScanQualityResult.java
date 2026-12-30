package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import java.math.BigDecimal;

/**
 * UC57, BR-30: kết quả chấm một ảnh. {@code darkPct}, {@code brightPct}, {@code meanLuma} không lưu
 * DB, chỉ để log và hiệu chỉnh ngưỡng.
 *
 * @param warning {@code blurry || exposure != CORRECT || !resolutionSufficient}, khớp {@code
 *     ck_scan_quality_assessments_warning}
 */
public record ScanQualityResult(
    BigDecimal sharpnessScore,
    boolean blurry,
    ExposureAssessment exposure,
    boolean resolutionSufficient,
    boolean warning,
    double darkPct,
    double brightPct,
    double meanLuma) {}
