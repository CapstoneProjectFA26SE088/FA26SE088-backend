package com.fa26se088.filmlink.entity.archive;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Consent cho lab dùng một khung làm ảnh mẫu (UC74, BR-66), bảng {@code scan_usage_consents}. Mỗi
 * lần cấp là một dòng; thu hồi thì ghi {@code revoked_at}, cấp lại là dòng mới.
 *
 * <p>Ràng buộc: {@code uq_scan_usage_consents_active} (một consent đang hiệu lực cho mỗi cặp khung,
 * lab), {@code ck_scan_usage_consents_revoked} ({@code revoked_at > granted_at}).
 */
@Getter
@Setter
@Entity
@Table(name = "scan_usage_consents")
public class ScanUsageConsent extends BaseEntity {

  @Column(name = "scan_file_id", nullable = false, updatable = false)
  private Long scanFileId;

  @Column(name = "film_lab_id", nullable = false, updatable = false)
  private Long filmLabId;

  @Column(name = "granted_by_account_id", nullable = false, updatable = false)
  private Long grantedByAccountId;

  @Column(name = "granted_at", nullable = false, updatable = false)
  private Instant grantedAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;
}
