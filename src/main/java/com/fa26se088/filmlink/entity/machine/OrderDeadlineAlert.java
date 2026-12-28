package com.fa26se088.filmlink.entity.machine;

import com.fa26se088.filmlink.entity.machine.enums.OrderDeadlineAlertType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Lần nhắc hạn trả của một đơn (UH-14), bảng {@code order_deadline_alerts}: một dòng mỗi đơn và mỗi
 * loại nhắc ({@code uq_order_deadline_alerts}).
 *
 * <p>Bảng không có {@code created_at}/{@code updated_at} (thời điểm là {@code first_alerted_at},
 * {@code last_alerted_at}) nên <b>không</b> kế thừa {@code BaseEntity}.
 */
@Getter
@Setter
@Entity
@Table(name = "order_deadline_alerts")
public class OrderDeadlineAlert {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "service_order_id", nullable = false, updatable = false)
  private Long serviceOrderId;

  @Enumerated(EnumType.STRING)
  @Column(name = "alert_type", nullable = false, length = 20, updatable = false)
  private OrderDeadlineAlertType alertType;

  @Column(name = "first_alerted_at", nullable = false, updatable = false)
  private Instant firstAlertedAt;

  @Column(name = "last_alerted_at", nullable = false)
  private Instant lastAlertedAt;

  /** Số lần đã nhắc lab, tính cả lần đầu. */
  @Column(name = "alert_count", nullable = false)
  private Short alertCount;

  /** Thời điểm báo Admin; chỉ có ở {@code OVERDUE}. */
  @Column(name = "admin_flagged_at")
  private Instant adminFlaggedAt;
}
