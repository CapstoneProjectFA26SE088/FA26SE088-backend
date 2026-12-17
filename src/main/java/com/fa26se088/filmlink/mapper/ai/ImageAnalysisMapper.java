package com.fa26se088.filmlink.mapper.ai;

import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisFilmStockResponse;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Chuyển {@link ImageAnalysis} sang DTO (UC40). Viết tay, không MapStruct. */
@Component
public class ImageAnalysisMapper {

  /**
   * @param filmStockNames id dòng phim → tên hiển thị (hãng + tên); id không có tên thì vẫn trả id
   * @param confidenceThreshold {@code IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD} hiện hành
   */
  public ImageAnalysisResponse toResponse(
      ImageAnalysis analysis, Map<Long, String> filmStockNames, BigDecimal confidenceThreshold) {
    BigDecimal confidence = analysis.getFilmStockConfidence();
    return new ImageAnalysisResponse(
        analysis.getId(),
        analysis.getScanFileId(),
        analysis.getStatus(),
        analysis.getAttemptCount(),
        filmStock(analysis.getPredictedFilmStockId(), filmStockNames),
        confidence,
        confidence != null && confidence.compareTo(confidenceThreshold) < 0,
        copy(analysis.getStyleTags()),
        analysis.getDescription(),
        analysis.isConfirmed(),
        analysis.getConfirmedStyleTags() == null ? null : copy(analysis.getConfirmedStyleTags()),
        filmStock(analysis.getCorrectedFilmStockId(), filmStockNames),
        analysis.getConfirmedAt(),
        analysis.getCorrectedAt());
  }

  /** Dòng phim kèm tên hiển thị; {@code id} null → null. */
  public ImageAnalysisFilmStockResponse filmStock(Long id, Map<Long, String> names) {
    return id == null ? null : new ImageAnalysisFilmStockResponse(id, names.get(id));
  }

  private static List<String> copy(List<String> tags) {
    return tags == null ? List.of() : List.copyOf(tags);
  }
}
