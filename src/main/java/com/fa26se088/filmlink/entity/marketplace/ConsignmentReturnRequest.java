package com.fa26se088.filmlink.entity.marketplace;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Yêu cầu trả hàng ký gửi trong vòng 7 ngày (ERD #38, UC66, BR-56), bảng {@code consignment_return_requests}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "consignment_return_requests")
public class ConsignmentReturnRequest extends BaseEntity {

  @Column(name = "consignment_sale_id", nullable = false, unique = true)
  private Long consignmentSaleId;

  @Column(name = "reason", nullable = false, length = 2000)
  private String reason;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ConsignmentReturnRequestStatus status = ConsignmentReturnRequestStatus.PENDING;

  @Column(name = "lab_response_note", length = 1000)
  private String labResponseNote;

  @Column(name = "responded_at")
  private Instant respondedAt;
}
