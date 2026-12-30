package com.fa26se088.filmlink.entity.ai;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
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
import lombok.Getter;
import lombok.Setter;

/**
 * Scan Quality Assessment (UC57, BR-30), bảng {@code scan_quality_assessments}: kết quả chấm một
 * Preview Scan. Chỉ là cảnh báo nội bộ cho Film Lab Owner, không trả cho Photographer.
 *
 * <p>Ràng buộc DB: mỗi ảnh tối đa một dòng ({@code uq_scan_quality_assessments_scan}); {@code
 * ck_scan_quality_assessments_warning}: {@code has_warning = is_blurry OR exposure_assessment <>
 * 'CORRECT' OR NOT is_resolution_sufficient}.
 *
 * <p>Bảng chỉ có {@code assessed_at}, không có {@code created_at} / {@code updated_at}, nên <b>không</b>
 * kế thừa {@code BaseEntity}.
 */
@Getter
@Setter
@Entity
@Table(name = "scan_quality_assessments")
public class ScanQualityAssessment {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "scan_file_id", nullable = false, updatable = false)
  private Long scanFileId;

  /** Phương sai Laplacian; càng cao càng nét. */
  @Column(name = "sharpness_score", nullable = false, precision = 10, scale = 2)
  private BigDecimal sharpnessScore;

  @Column(name = "is_blurry", nullable = false)
  private boolean blurry;

  @Enumerated(EnumType.STRING)
  @Column(name = "exposure_assessment", nullable = false, length = 20)
  private ExposureAssessment exposureAssessment;

  @Column(name = "is_resolution_sufficient", nullable = false)
  private boolean resolutionSufficient;

  @Column(name = "has_warning", nullable = false)
  private boolean warning;

  @Column(name = "assessed_at", nullable = false)
  private Instant assessedAt;
}
