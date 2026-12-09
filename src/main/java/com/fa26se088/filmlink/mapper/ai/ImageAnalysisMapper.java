package com.fa26se088.filmlink.mapper.ai;

import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisFilmStockResponse;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Chuyển {@link ImageAnalysis} sang DTO (UC40). Viết tay, không MapStruct. */
@Component
public class ImageAnalysisMapper {

  /**
   * @param filmStockNames id dòng phim → tên hiển thị (hãng + tên); id không có tên thì vẫn trả id
   */
  public ImageAnalysisResponse toResponse(ImageAnalysis analysis, Map<Long, String> filmStockNames) {
    return new ImageAnalysisResponse(
        analysis.getId(),
        analysis.getScanFileId(),
        analysis.getStatus(),
        analysis.getAttemptCount(),
        filmStock(analysis.getPredictedFilmStockId(), filmStockNames),
        analysis.getFilmStockConfidence(),
        copy(analysis.getStyleTags()),
        analysis.getDescription(),
        analysis.isConfirmed(),
        analysis.getConfirmedStyleTags() == null ? null : copy(analysis.getConfirmedStyleTags()),
        filmStock(analysis.getCorrectedFilmStockId(), filmStockNames),
        analysis.getConfirmedAt(),
        analysis.getCorrectedAt());
  }

  private static ImageAnalysisFilmStockResponse filmStock(Long id, Map<Long, String> names) {
    return id == null ? null : new ImageAnalysisFilmStockResponse(id, names.get(id));
  }

  private static List<String> copy(List<String> tags) {
    return tags == null ? List.of() : List.copyOf(tags);
  }
}
