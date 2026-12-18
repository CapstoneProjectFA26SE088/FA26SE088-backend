package com.fa26se088.filmlink.dto.archive.response;

import java.net.URI;
import java.time.Instant;

/**
 * Một ảnh mẫu trên trang lab công khai (UC74, BR-66).
 *
 * @param previewUrl ảnh xem trước có watermark và metadata tác giả (BR-69), link ký 15 phút
 * @param authorDisplayName tên hiển thị của Photographer giữ bản quyền
 */
public record LabSampleResponse(
    URI previewUrl, Short frameNumber, Instant grantedAt, String authorDisplayName) {}
