package com.fa26se088.filmlink.entity.ai;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Image Analysis (UC40, non-screen #12), bảng {@code image_analyses}: gợi ý dòng phim + style tag
 * cho một Preview Scan trong Digital Film Archive.
 *
 * <p>BR-67, M-06: AI chỉ <b>gợi ý</b>. {@link #styleTags} là gợi ý thô của AI; {@link
 * #confirmedStyleTags} là tag người dùng giữ lại khi xác nhận. {@code corrected_*} lưu cặp nhãn khi
 * người dùng sửa dòng phim. Ràng buộc DB: {@code ck_image_analyses_confirmation} ({@code
 * is_confirmed} ⇔ có {@code confirmed_at} ⇔ có {@code confirmed_by_account_id}), {@code
 * ck_image_analyses_correction} (ba cột {@code corrected_*} cùng null hoặc cùng có), {@code
 * uq_image_analyses_scan}.
 *
 * <p>Không map {@code photo_feed_post_image_id} (Photo Feed chưa làm) và {@code embedding}, {@code
 * embedding_model}: hai cột này ghi và tìm bằng native query trong {@code ImageAnalysisRepository}.
 */
@Getter
@Setter
@Entity
@Table(name = "image_analyses")
public class ImageAnalysis extends BaseEntity {

  @Column(name = "scan_file_id", updatable = false)
  private Long scanFileId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ImageAnalysisStatus status = ImageAnalysisStatus.PENDING;

  @Column(name = "attempt_count", nullable = false)
  private Short attemptCount = 0;

  @Column(name = "last_error", length = 1000)
  private String lastError;

  /**
   * Dòng phim AI chọn trong danh mục, kể cả khi {@link #filmStockConfidence} dưới {@code
   * IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD} (API đánh dấu {@code lowConfidence}).
   */
  @Column(name = "predicted_film_stock_id")
  private Long predictedFilmStockId;

  @Column(name = "film_stock_confidence", precision = 4, scale = 3)
  private BigDecimal filmStockConfidence;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "style_tags", columnDefinition = "text[]")
  private List<String> styleTags;

  @Column(name = "is_confirmed", nullable = false)
  private boolean confirmed;

  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  @Column(name = "confirmed_by_account_id")
  private Long confirmedByAccountId;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "confirmed_style_tags", columnDefinition = "text[]")
  private List<String> confirmedStyleTags;

  @Column(name = "description", columnDefinition = "text")
  private String description;

  @Column(name = "corrected_film_stock_id")
  private Long correctedFilmStockId;

  @Column(name = "corrected_by_account_id")
  private Long correctedByAccountId;

  @Column(name = "corrected_at")
  private Instant correctedAt;
}
