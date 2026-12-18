package com.fa26se088.filmlink.dto.archive.response;

import com.fa26se088.filmlink.entity.archive.enums.SampleConsentStatus;
import java.net.URI;
import java.time.Instant;

/**
 * Một khung và trạng thái consent ảnh mẫu (UC74, BR-66).
 *
 * @param previewUrl ảnh xem trước có watermark (BR-69), link ký 15 phút
 * @param grantedAt lúc cấp consent đang hiệu lực; {@code null} khi {@code NONE}
 */
public record SampleConsentFrameResponse(
    Long scanFileId,
    Short frameNumber,
    URI previewUrl,
    SampleConsentStatus consent,
    Instant grantedAt) {}
