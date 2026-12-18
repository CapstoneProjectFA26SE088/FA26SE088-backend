package com.fa26se088.filmlink.entity.archive;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Nghĩa vụ xoá bản sao scan của lab (UC75, BR-65), bảng {@code scan_copy_deletions}: một dòng mỗi
 * đơn ({@code uq_scan_copy_deletions_order}). {@code confirmed_at} và {@code
 * confirmed_by_account_id} luôn đi cùng nhau; đã xác nhận thì không rút lại.
 */
@Getter
@Setter
@Entity
@Table(name = "scan_copy_deletions")
public class ScanCopyDeletion extends BaseEntity {

  @Column(name = "service_order_id", nullable = false, updatable = false)
  private Long serviceOrderId;

  @Column(name = "film_lab_id", nullable = false, updatable = false)
  private Long filmLabId;

  @Column(name = "due_at", nullable = false, updatable = false)
  private Instant dueAt;

  @Column(name = "reminder_count", nullable = false)
  private Short reminderCount = 0;

  @Column(name = "last_reminded_at")
  private Instant lastRemindedAt;

  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  @Column(name = "confirmed_by_account_id")
  private Long confirmedByAccountId;
}
