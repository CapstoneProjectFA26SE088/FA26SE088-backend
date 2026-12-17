package com.fa26se088.filmlink.dto.ai.response;

import java.math.BigDecimal;

/**
 * Một ảnh tương tự trong Digital Film Archive của chính Photographer (UC40, BR-04).
 *
 * @param analysisId id phân tích của ảnh này (gọi tiếp {@code /similar} được)
 * @param scanFileId id ảnh xem trước
 * @param archiveRollId cuộn chứa ảnh trong archive
 * @param previewUrl link xem ảnh có chữ ký, hết hạn như link trong archive (NFR-PRI-02)
 * @param similarity độ giống 0..1 (1 − khoảng cách cosine, âm thì lấy 0), 3 chữ số thập phân
 * @param filmStock dòng phim Photographer sửa nếu có, không thì gợi ý của AI; {@code null} khi
 *     không có cả hai
 */
public record SimilarImageResponse(
    Long analysisId,
    Long scanFileId,
    Long archiveRollId,
    String previewUrl,
    BigDecimal similarity,
    ImageAnalysisFilmStockResponse filmStock) {}
