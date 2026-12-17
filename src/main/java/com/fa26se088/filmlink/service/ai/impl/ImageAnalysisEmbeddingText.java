package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import java.util.List;
import java.util.StringJoiner;

/**
 * UC40: chuỗi văn bản đại diện cho một ảnh khi tạo embedding (thiết kế C5: embed phần mô tả, không
 * trích đặc trưng pixel). Hàm thuần.
 */
final class ImageAnalysisEmbeddingText {

  private ImageAnalysisEmbeddingText() {}

  /**
   * Ba dòng, bỏ dòng trống: mô tả, style tag (cách nhau bằng dấu phẩy), tên dòng phim. Lựa chọn của
   * Photographer được ưu tiên hơn gợi ý của AI ({@link #effectiveStyleTags}, {@link
   * #effectiveFilmStockId}).
   *
   * @param filmStockName tên của {@link #effectiveFilmStockId}; có thể {@code null}
   * @return chuỗi rỗng khi ảnh không có thông tin nào để embed
   */
  static String of(ImageAnalysis analysis, String filmStockName) {
    StringJoiner text = new StringJoiner("\n");
    addIfPresent(text, analysis.getDescription());
    addIfPresent(text, String.join(", ", effectiveStyleTags(analysis)));
    addIfPresent(text, filmStockName);
    return text.toString();
  }

  /** BR-67: tag đã xác nhận (kể cả rỗng = bỏ hết) nếu Photographer đã xác nhận, không thì của AI. */
  static List<String> effectiveStyleTags(ImageAnalysis analysis) {
    List<String> tags =
        analysis.isConfirmed() ? analysis.getConfirmedStyleTags() : analysis.getStyleTags();
    return tags == null ? List.of() : tags;
  }

  /** BR-67: dòng phim Photographer sửa nếu có, không thì gợi ý của AI. */
  static Long effectiveFilmStockId(ImageAnalysis analysis) {
    return analysis.getCorrectedFilmStockId() != null
        ? analysis.getCorrectedFilmStockId()
        : analysis.getPredictedFilmStockId();
  }

  private static void addIfPresent(StringJoiner text, String value) {
    if (value != null && !value.isBlank()) {
      text.add(value.strip());
    }
  }
}
