package com.fa26se088.filmlink.entity.ai;

import com.fa26se088.filmlink.entity.ai.enums.ColorBalanceSource;
import com.fa26se088.filmlink.entity.ai.enums.NegativeFilmType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Một lần chuyển âm bản → dương bản (UC78, BR-72), bảng {@code negative_conversions}.
 *
 * <p>Bảng không có {@code updated_at} nên <b>không</b> kế thừa {@code BaseEntity}: dòng chỉ đổi khi
 * Photographer lưu ({@code saved_*}, có {@link #savedAt}) và khi job dọn xoá ảnh tạm của bản đã lưu.
 * {@link #createdAt} do service gán từ {@code Clock}.
 *
 * <p>{@link #suggestedBalance} và {@link #savedBalance} là jsonb {@code {temperature, tint,
 * explanation}} (khoảng -100..100 như profile scan F-26).
 */
@Getter
@Setter
@Entity
@Table(name = "negative_conversions")
public class NegativeConversion {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "account_id", nullable = false)
  private Long accountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "film_type", nullable = false, length = 10)
  private NegativeFilmType filmType;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "input_sha256", nullable = false, length = 64)
  private String inputSha256;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "inverted_sha256", nullable = false, length = 64)
  private String invertedSha256;

  @Column(name = "width", nullable = false)
  private Short width;

  @Column(name = "height", nullable = false)
  private Short height;

  @Column(name = "frame_detected", nullable = false)
  private Boolean frameDetected;

  @Column(name = "neutral_blob_key", length = 500)
  private String neutralBlobKey;

  @Column(name = "suggested_blob_key", length = 500)
  private String suggestedBlobKey;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "suggested_balance", nullable = false)
  private Map<String, Object> suggestedBalance;

  @Enumerated(EnumType.STRING)
  @Column(name = "balance_source", nullable = false, length = 20)
  private ColorBalanceSource balanceSource;

  @Column(name = "saved_blob_key", length = 500)
  private String savedBlobKey;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "saved_sha256", length = 64)
  private String savedSha256;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "saved_balance")
  private Map<String, Object> savedBalance;

  @Column(name = "saved_at")
  private Instant savedAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;
}
