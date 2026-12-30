package com.fa26se088.filmlink.dto.ai.response;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * UC57: kết quả chấm một Preview Scan. {@code status = PENDING} thì mọi trường từ {@code
 * sharpnessScore} trở đi là {@code null}.
 */
public record ScanQualityFrameResponse(
    Long scanFileId,
    Short frameNumber,
    Short widthPx,
    Short heightPx,
    ScanQualityStatus status,
    BigDecimal sharpnessScore,
    Boolean blurry,
    ExposureAssessment exposure,
    Boolean resolutionSufficient,
    Boolean warning,
    Instant assessedAt) {}
