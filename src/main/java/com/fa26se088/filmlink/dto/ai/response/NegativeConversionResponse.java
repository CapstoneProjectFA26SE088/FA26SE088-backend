package com.fa26se088.filmlink.dto.ai.response;

import java.time.Instant;

/**
 * Một lần chuyển âm bản → dương bản (UC78, BR-72).
 *
 * @param filmType {@code C41} | {@code BW}
 * @param frameDetected {@code true} nếu đã cắt viền nền phim; {@code false} = dùng cả ảnh
 * @param width chiều rộng ảnh kết quả (px), cạnh dài ≤ 2048
 * @param height chiều cao ảnh kết quả (px)
 * @param neutralUrl link ký của ảnh đảo màu trung tính; {@code null} khi ảnh tạm đã hết 24 giờ
 * @param suggestedUrl link ký của ảnh đã áp gợi ý cân bằng màu; {@code null} như {@code neutralUrl}
 * @param invertedSha256 SHA-256 của JPEG trung tính; cùng ảnh + loại phim thì giống hệt
 * @param suggestedBalance gợi ý cân bằng màu
 * @param balanceSource {@code AI} | {@code AUTO_WHITE_BALANCE} | {@code NOT_APPLICABLE}
 * @param messageCode {@code MSG29} khi {@code balanceSource = AUTO_WHITE_BALANCE}, khác thì {@code
 *     null}
 * @param expiresAt thời điểm ảnh tạm bị xoá (tạo + 24 giờ)
 * @param savedAt thời điểm lưu; {@code null} nếu chưa lưu
 * @param savedUrl link ký của bản đã lưu (watermark, EXIF/XMP); {@code null} nếu chưa lưu
 * @param savedSha256 SHA-256 của đúng file đã lưu (BR-69)
 * @param savedBalance giá trị đã lưu ({@code explanation = null})
 */
public record NegativeConversionResponse(
    Long id,
    String filmType,
    Boolean frameDetected,
    Integer width,
    Integer height,
    String neutralUrl,
    String suggestedUrl,
    String invertedSha256,
    ColorBalanceResponse suggestedBalance,
    String balanceSource,
    String messageCode,
    Instant expiresAt,
    Instant savedAt,
    String savedUrl,
    String savedSha256,
    ColorBalanceResponse savedBalance) {}
