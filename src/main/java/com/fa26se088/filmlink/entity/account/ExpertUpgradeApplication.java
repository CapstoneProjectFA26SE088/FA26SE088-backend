package com.fa26se088.filmlink.entity.account;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Expert Upgrade Application (ERD #7, UC09, UC10), bảng {@code expert_upgrade_applications}. Mỗi
 * tài khoản tối đa một hồ sơ {@code PENDING_REVIEW} ({@code
 * uq_expert_upgrade_applications_one_pending}).
 */
@Getter
@Setter
@Entity
@Table(name = "expert_upgrade_applications")
public class ExpertUpgradeApplication extends BaseEntity {

  @Column(name = "applicant_account_id", nullable = false)
  private Long applicantAccountId;

  /** 1–3 link, mỗi link một dòng. */
  @Column(name = "portfolio_url", nullable = false, length = 500)
  private String portfolioUrl;

  @Column(name = "experience_summary", nullable = false, length = 2000)
  private String experienceSummary;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ExpertApplicationStatus status = ExpertApplicationStatus.PENDING_REVIEW;

  @Column(name = "rejection_reason", length = 500)
  private String rejectionReason;

  @Column(name = "reviewed_by_account_id")
  private Long reviewedByAccountId;

  @Column(name = "reviewed_at")
  private Instant reviewedAt;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version;
}
