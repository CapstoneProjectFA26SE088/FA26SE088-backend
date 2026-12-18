package com.fa26se088.filmlink.entity.payment;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.payment.enums.SanctionLiftReason;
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
 * Lịch sử và trạng thái chế tài nợ hoa hồng quá hạn của Film Lab (ERD #30, UC34, BR-21), bảng
 * {@code lab_sanctions}. Mỗi lab có tối đa một dòng hiệu lực ({@code lifted_at IS NULL}).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "lab_sanctions")
public class LabSanction extends BaseEntity {

  @Column(name = "film_lab_id", nullable = false)
  private Long filmLabId;

  @Column(name = "commission_debt_id", nullable = false)
  private Long commissionDebtId;

  @Column(name = "sanction_level", nullable = false)
  private Short sanctionLevel;

  @Column(name = "applied_at", nullable = false)
  private Instant appliedAt;

  @Column(name = "lifted_at")
  private Instant liftedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "lift_reason", length = 20)
  private SanctionLiftReason liftReason;
}
