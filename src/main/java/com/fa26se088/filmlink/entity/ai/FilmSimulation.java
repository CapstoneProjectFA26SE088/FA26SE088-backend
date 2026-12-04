package com.fa26se088.filmlink.entity.ai;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Một ảnh giả lập kết quả film (UC76, BR-70), bảng {@code film_simulations}.
 *
 * <p>Bảng không có {@code updated_at} nên <b>không</b> kế thừa {@code BaseEntity}; {@link
 * #createdAt} do service gán từ {@code Clock}. Dòng không bao giờ được sửa; job dọn xoá cả blob lẫn
 * dòng khi quá {@link #expiresAt}.
 *
 * <p>{@link #formatPreset} lưu mã ({@code 35MM}, {@code 120_645}…) dạng chuỗi vì tên hằng Java không
 * bắt đầu bằng chữ số; service đổi qua {@code FormatPreset#fromCode}.
 */
@Getter
@Setter
@Entity
@Table(name = "film_simulations")
public class FilmSimulation {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "account_id", nullable = false)
  private Long accountId;

  @Column(name = "film_stock_id", nullable = false)
  private Long filmStockId;

  @Column(name = "profile_version", nullable = false)
  private Short profileVersion;

  @Column(name = "format_preset", nullable = false, length = 20)
  private String formatPreset;

  @Column(name = "push_pull_stops", nullable = false)
  private Short pushPullStops;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "input_sha256", nullable = false, length = 64)
  private String inputSha256;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "output_sha256", nullable = false, length = 64)
  private String outputSha256;

  @Column(name = "preview_blob_key", nullable = false, length = 500)
  private String previewBlobKey;

  @Column(name = "width_px", nullable = false)
  private Short widthPx;

  @Column(name = "height_px", nullable = false)
  private Short heightPx;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;
}
