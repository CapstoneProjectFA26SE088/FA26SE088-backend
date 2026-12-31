package com.fa26se088.filmlink.dto.ai.response;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * UC57: kết quả chấm một Preview Scan. {@code status = PENDING} thì mọi trường từ {@code
 * sharpnessScore} trở đi là {@code null}.
 *
 * @param warning kết quả của riêng thuật toán
 * @param lumaStdDev {@code null} với ảnh chấm trước khi có tiêu chí ít chi tiết
 * @param lowDetail ảnh ít chi tiết nên không kết luận mờ
 * @param llmReason lý do tiếng Việt; có thể {@code null}
 * @param effectiveWarning cảnh báo cuối cùng, dùng để hiển thị cho lab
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
    Instant assessedAt,
    BigDecimal lumaStdDev,
    Boolean lowDetail,
    ScanQualityLlmVerdict llmVerdict,
    String llmReason,
    Boolean effectiveWarning) {}
