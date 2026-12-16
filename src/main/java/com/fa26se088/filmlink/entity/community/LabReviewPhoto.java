package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Ảnh của Lab Review (UC37), bảng {@code lab_review_photos}, tối đa 5 ảnh. Chỉ lưu blobKey. {@link
 * #displayOrder} 1..5, duy nhất trong một đánh giá ({@code uq_lab_review_photos_order}).
 */
@Getter
@Setter
@Entity
@Table(name = "lab_review_photos")
public class LabReviewPhoto extends BaseEntity {

  @Column(name = "lab_review_id", nullable = false)
  private Long labReviewId;

  @Column(name = "blob_key", nullable = false, length = 500)
  private String blobKey;

  @Column(name = "display_order", nullable = false)
  private Short displayOrder;
}
