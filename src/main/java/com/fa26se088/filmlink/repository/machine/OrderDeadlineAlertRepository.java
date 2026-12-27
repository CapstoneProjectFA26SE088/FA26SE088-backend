package com.fa26se088.filmlink.repository.machine;

import com.fa26se088.filmlink.entity.machine.OrderDeadlineAlert;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * UH-14: ghi nhận các lần nhắc hạn trả đơn. Điều kiện chống gửi trùng nằm ngay trong câu lệnh, nên
 * job chạy lại hoặc hai instance cùng chạy cũng chỉ một bên ghi được.
 */
public interface OrderDeadlineAlertRepository extends JpaRepository<OrderDeadlineAlert, Long> {

  /**
   * Ghi lần nhắc {@code AT_RISK} duy nhất của đơn.
   *
   * @return 1 nếu vừa ghi, 0 nếu đơn đã được nhắc
   */
  @Modifying
  @Query(
      value =
          "INSERT INTO order_deadline_alerts"
              + " (service_order_id, alert_type, first_alerted_at, last_alerted_at)"
              + " VALUES (:orderId, 'AT_RISK', :now, :now)"
              + " ON CONFLICT (service_order_id, alert_type) DO NOTHING",
      nativeQuery = true)
  int insertAtRiskIfAbsent(@Param("orderId") Long orderId, @Param("now") Instant now);

  /**
   * Ghi lần nhắc {@code OVERDUE} đầu tiên của đơn, kèm thời điểm báo Admin.
   *
   * @return 1 nếu vừa ghi, 0 nếu đơn đã được nhắc
   */
  @Modifying
  @Query(
      value =
          "INSERT INTO order_deadline_alerts"
              + " (service_order_id, alert_type, first_alerted_at, last_alerted_at,"
              + " admin_flagged_at)"
              + " VALUES (:orderId, 'OVERDUE', :now, :now, :now)"
              + " ON CONFLICT (service_order_id, alert_type) DO NOTHING",
      nativeQuery = true)
  int insertOverdueIfAbsent(@Param("orderId") Long orderId, @Param("now") Instant now);

  /**
   * Ghi thêm một lần nhắc {@code OVERDUE}, nếu hôm nay chưa nhắc và chưa đủ {@code maxAlerts} lần.
   *
   * @param startOfDay 00:00 hôm nay theo giờ Việt Nam
   * @return 1 nếu vừa ghi, 0 nếu không còn thoả điều kiện
   */
  @Modifying
  @Query(
      value =
          "UPDATE order_deadline_alerts"
              + " SET alert_count = alert_count + 1, last_alerted_at = :now"
              + " WHERE service_order_id = :orderId AND alert_type = 'OVERDUE'"
              + " AND last_alerted_at < :startOfDay AND alert_count < :maxAlerts",
      nativeQuery = true)
  int markOverdueRepeated(
      @Param("orderId") Long orderId,
      @Param("now") Instant now,
      @Param("startOfDay") Instant startOfDay,
      @Param("maxAlerts") int maxAlerts);
}
