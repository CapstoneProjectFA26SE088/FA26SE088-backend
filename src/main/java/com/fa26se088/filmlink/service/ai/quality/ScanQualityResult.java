package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import java.math.BigDecimal;

/**
 * UC57, BR-30: kết quả chấm một ảnh. {@code darkPct}, {@code brightPct}, {@code meanLuma} không lưu
 * DB, chỉ để log và hiệu chỉnh ngưỡng.
 *
 * @param warning {@code blurry || exposure != CORRECT || !resolutionSufficient}, khớp {@code
 *     ck_scan_quality_assessments_warning}
 * @param lumaStdDev độ lệch chuẩn luma của ảnh đã thu nhỏ và cắt viền
 * @param lowDetail ảnh quá ít chi tiết (trời, sương…) để kết luận mờ; khi đó {@code blurry = false}
 */
public record ScanQualityResult(
    BigDecimal sharpnessScore,
    boolean blurry,
    ExposureAssessment exposure,
    boolean resolutionSufficient,
    boolean warning,
    double darkPct,
    double brightPct,
    double meanLuma,
    BigDecimal lumaStdDev,
    boolean lowDetail) {}
