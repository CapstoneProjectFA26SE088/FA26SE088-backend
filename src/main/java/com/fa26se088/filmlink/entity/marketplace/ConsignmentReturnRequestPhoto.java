package com.fa26se088.filmlink.entity.marketplace;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Ảnh bằng chứng đính kèm yêu cầu trả hàng ký gửi (UC66), bảng {@code consignment_return_request_photos}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "consignment_return_request_photos")
public class ConsignmentReturnRequestPhoto extends BaseEntity {

  @Column(name = "consignment_return_request_id", nullable = false)
  private Long consignmentReturnRequestId;

  @Column(name = "blob_key", nullable = false, length = 500)
  private String blobKey;

  @Column(name = "display_order", nullable = false)
  private Short displayOrder;
}
