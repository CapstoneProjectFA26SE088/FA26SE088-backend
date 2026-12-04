package com.fa26se088.filmlink.dto.ai.response;

import java.time.Instant;

/**
 * Ảnh giả lập kết quả film (UC76, BR-70).
 *
 * @param filmStockName "{manufacturer} {stockName}", ví dụ "Kodak Portra 400"
 * @param formatPreset {@code 35MM} | {@code 120_645} | {@code 120_66} | {@code 120_67}
 * @param previewUrl link tải có chữ ký, hết hạn theo {@code filmlink.storage.signed-url-ttl}
 * @param outputSha256 SHA-256 của file JPEG; cùng đầu vào thì giống hệt
 * @param expiresAt thời điểm ảnh bị xoá (tạo + 24 giờ)
 * @param notice MSG40
 */
public record FilmSimulationResponse(
    Long id,
    Long filmStockId,
    String filmStockName,
    String formatPreset,
    Integer pushPullStops,
    String previewUrl,
    Integer widthPx,
    Integer heightPx,
    String outputSha256,
    Instant expiresAt,
    String notice) {}
