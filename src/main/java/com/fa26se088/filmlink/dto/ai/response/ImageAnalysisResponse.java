package com.fa26se088.filmlink.dto.ai.response;

import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Phân tích một ảnh xem trước (UC40). BR-67: mọi trường {@code suggested*}, {@code styleTags},
 * {@code description} chỉ là <b>gợi ý</b> của AI; {@code confirmed*} / {@code correctedFilmStock}
 * là lựa chọn của Photographer.
 *
 * @param suggestedFilmStock dòng phim AI gợi ý, kể cả khi độ tin cậy thấp; {@code null} khi AI
 *     không chọn được dòng phim nào trong danh mục (ví dụ ảnh không giống ảnh phim)
 * @param confidence độ tin cậy 0..1 của dòng phim AI đoán; {@code null} khi không có gợi ý
 * @param lowConfidence {@code confidence} dưới ngưỡng {@code IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD}
 *     hiện hành; {@code false} khi không có {@code confidence}
 * @param styleTags tag AI gợi ý (thô)
 * @param confirmedStyleTags tag Photographer giữ lại khi xác nhận
 * @param correctedFilmStock dòng phim Photographer sửa (khác gợi ý)
 */
public record ImageAnalysisResponse(
    Long id,
    Long scanFileId,
    ImageAnalysisStatus status,
    Short attemptCount,
    ImageAnalysisFilmStockResponse suggestedFilmStock,
    BigDecimal confidence,
    boolean lowConfidence,
    List<String> styleTags,
    String description,
    boolean confirmed,
    List<String> confirmedStyleTags,
    ImageAnalysisFilmStockResponse correctedFilmStock,
    Instant confirmedAt,
    Instant correctedAt) {}
