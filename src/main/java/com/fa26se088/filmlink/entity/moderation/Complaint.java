package com.fa26se088.filmlink.entity.moderation;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintParty;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Khiếu nại tiền và đơn hàng / giao dịch ký gửi (ERD #49, UC51, UC52), bảng {@code complaints}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "complaints")
public class Complaint extends BaseEntity {

  @Column(name = "complaint_code", nullable = false, unique = true, length = 20)
  private String complaintCode;

  @Column(name = "raised_by_account_id", nullable = false)
  private Long raisedByAccountId;

  @Column(name = "service_order_id")
  private Long serviceOrderId;

  @Column(name = "consignment_sale_id")
  private Long consignmentSaleId;

  @Enumerated(EnumType.STRING)
  @Column(name = "complaint_type", nullable = false, length = 30)
  private ComplaintType complaintType;

  @Column(name = "description", nullable = false, length = 2000)
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 25)
  private ComplaintStatus status = ComplaintStatus.OPEN;

  @Column(name = "information_requested_at")
  private Instant informationRequestedAt;

  @Column(name = "information_due_at")
  private Instant informationDueAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "information_target_party", length = 20)
  private ComplaintParty informationTargetParty;

  @Column(name = "information_request_message", length = 500)
  private String informationRequestMessage;

  @Enumerated(EnumType.STRING)
  @Column(name = "conclusion", length = 20)
  private ComplaintConclusion conclusion;

  @Column(name = "resolution_reason", length = 2000)
  private String resolutionReason;

  @Column(name = "refund_amount_vnd")
  private Long refundAmountVnd;

  @Column(name = "is_commission_waived", nullable = false)
  private boolean commissionWaived = false;

  @Column(name = "resolved_by_account_id")
  private Long resolvedByAccountId;

  @Column(name = "resolved_at")
  private Instant resolvedAt;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version = 0;
}
