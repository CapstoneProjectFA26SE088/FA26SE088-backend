package com.fa26se088.filmlink.entity.marketplace.pricing;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Hàng đợi rà soát ngoại lệ giá bởi Admin ({@code PR-02} cực đoan và {@code PR-08} spam), bảng
 * {@code price_exception_reviews}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "price_exception_reviews")
public class PriceExceptionReview extends BaseEntity {

  @Column(name = "reference_snapshot_id", nullable = false)
  private Long referenceSnapshotId;

  @Column(name = "price_offer_id")
  private Long priceOfferId;

  @Column(name = "trigger_rule_code", nullable = false, length = 20)
  private String triggerRuleCode;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private PriceExceptionReviewStatus status = PriceExceptionReviewStatus.PENDING;

  @Column(name = "lab_justification", length = 500)
  private String labJustification;

  @Column(name = "admin_notes", length = 500)
  private String adminNotes;

  @Column(name = "reviewed_by_account_id")
  private Long reviewedByAccountId;

  @Column(name = "reviewed_at")
  private Instant reviewedAt;
}
