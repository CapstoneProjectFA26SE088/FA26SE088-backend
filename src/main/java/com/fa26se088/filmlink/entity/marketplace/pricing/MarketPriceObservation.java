package com.fa26se088.filmlink.entity.marketplace.pricing;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Bản ghi quan sát giá thị trường (Layer 1 &amp; Layer 2), bảng {@code market_price_observations}.
 *
 * <p>Tách biệt tuyệt đối giữa {@link PriceSpaceType#SOLD_TRANSACTION} và {@link
 * PriceSpaceType#ASKING_LISTING} (V4 Algo 1).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "market_price_observations")
public class MarketPriceObservation extends BaseEntity {

  @Enumerated(EnumType.STRING)
  @Column(name = "price_space", nullable = false, length = 20)
  private PriceSpaceType priceSpace;

  @Enumerated(EnumType.STRING)
  @Column(name = "source_type", nullable = false, length = 30)
  private PriceObservationSource sourceType;

  @Column(name = "external_ref", length = 120)
  private String externalRef;

  @Column(name = "consignment_sale_id")
  private Long consignmentSaleId;

  @Enumerated(EnumType.STRING)
  @Column(name = "asset_type", nullable = false, length = 20)
  private ConsignmentItemType assetType;

  @Column(name = "brand", length = 60)
  private String brand;

  @Column(name = "raw_model", nullable = false, length = 150)
  private String rawModel;

  @Column(name = "normalized_model", length = 100)
  private String normalizedModel;

  @Column(name = "variant", length = 60)
  private String variant;

  @Column(name = "lens_mount", length = 40)
  private String lensMount;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "condition_grade", length = 1)
  private ConditionGrade conditionGrade;

  @Enumerated(EnumType.STRING)
  @Column(name = "functional_status", nullable = false, length = 20)
  private FunctionalStatus functionalStatus = FunctionalStatus.WORKING;

  @Column(name = "has_optical_defect")
  private Boolean hasOpticalDefect;

  @Column(name = "is_combo_bundle", nullable = false)
  private boolean comboBundle = false;

  @Column(name = "is_noise", nullable = false)
  private boolean noise = false;

  @Enumerated(EnumType.STRING)
  @Column(name = "eligibility", nullable = false, length = 20)
  private ObservationEligibility eligibility;

  @Column(name = "observed_price_vnd", nullable = false)
  private Long observedPriceVnd;

  @Column(name = "district", length = 100)
  private String district;

  @Column(name = "seller_hash", length = 64)
  private String sellerHash;

  @Column(name = "observed_at", nullable = false)
  private Instant observedAt;
}
