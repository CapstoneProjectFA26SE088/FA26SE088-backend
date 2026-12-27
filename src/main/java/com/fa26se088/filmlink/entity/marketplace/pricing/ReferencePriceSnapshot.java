package com.fa26se088.filmlink.entity.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Bản chụp giá tham khảo bất biến (append-only) cho thiết bị ký gửi (V4.0 Layer 4), bảng {@code
 * reference_price_snapshots}.
 *
 * <p>Không kế thừa {@code BaseEntity} vì không có cột {@code updated_at} và được bảo vệ bởi
 * trigger {@code trg_append_only()}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Immutable
@Table(name = "reference_price_snapshots")
public class ReferencePriceSnapshot {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "consignment_item_id", nullable = false, updatable = false)
  private Long consignmentItemId;

  @Column(name = "condition_report_id", nullable = false, updatable = false)
  private Long conditionReportId;

  @Enumerated(EnumType.STRING)
  @Column(name = "price_space_used", nullable = false, length = 20, updatable = false)
  private PriceSpaceType priceSpaceUsed;

  @Enumerated(EnumType.STRING)
  @Column(name = "match_level", nullable = false, length = 20, updatable = false)
  private MatchLevel matchLevel;

  @Column(name = "raw_sample_count", nullable = false, updatable = false)
  private Integer rawSampleCount = 0;

  @Column(name = "unique_sample_count", nullable = false, updatable = false)
  private Integer uniqueSampleCount = 0;

  @Column(name = "duplicate_ratio", nullable = false, precision = 5, scale = 4, updatable = false)
  private BigDecimal duplicateRatio = BigDecimal.ZERO;

  @Column(name = "q1_vnd", updatable = false)
  private Long q1Vnd;

  @Column(name = "q2_median_vnd", updatable = false)
  private Long q2MedianVnd;

  @Column(name = "q3_vnd", updatable = false)
  private Long q3Vnd;

  @Column(name = "iqr_vnd", updatable = false)
  private Long iqrVnd;

  @Column(name = "lower_soft_fence_vnd", updatable = false)
  private Long lowerSoftFenceVnd;

  @Column(name = "upper_soft_fence_vnd", updatable = false)
  private Long upperSoftFenceVnd;

  @Column(name = "lower_extreme_fence_vnd", updatable = false)
  private Long lowerExtremeFenceVnd;

  @Column(name = "upper_extreme_fence_vnd", updatable = false)
  private Long upperExtremeFenceVnd;

  @Column(name = "dispersion_ratio", precision = 6, scale = 4, updatable = false)
  private BigDecimal dispersionRatio;

  @Column(name = "suggested_price_vnd", updatable = false)
  private Long suggestedPriceVnd;

  @Column(name = "confidence_score", nullable = false, precision = 5, scale = 4, updatable = false)
  private BigDecimal confidenceScore;

  @Enumerated(EnumType.STRING)
  @Column(name = "confidence_tier", nullable = false, length = 10, updatable = false)
  private ConfidenceTier confidenceTier;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "rule_tags", nullable = false, updatable = false)
  private List<String> ruleTags = new ArrayList<>();

  @Column(name = "engine_version", nullable = false, length = 20, updatable = false)
  private String engineVersion;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "config_snapshot", nullable = false, updatable = false)
  private Map<String, Object> configSnapshot;

  @Column(name = "computed_at", nullable = false, updatable = false)
  private Instant computedAt;
}
