package com.fa26se088.filmlink.service.dashboard.impl;

import com.fa26se088.filmlink.dto.dashboard.response.CancelledOrdersResponse;
import com.fa26se088.filmlink.dto.dashboard.response.OrderKpiResponse;
import com.fa26se088.filmlink.dto.dashboard.response.TopLabResponse;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC56 (A5): KPI đơn hàng toàn sàn, luôn ba câu SQL. Theo mẫu {@code LabPerformanceReader}, ở đây
 * chỉ <b>đọc</b> bằng SQL, không inject service của domain khác chỉ để đếm.
 */
@Component
@RequiredArgsConstructor
class OrderKpiReader {

  /**
   * BR-43: dưới số đơn tới hạn này thì chưa đủ dữ liệu. Chép từ {@code
   * service.lab.impl.LabPerformanceReader#ON_TIME_MIN_ORDERS}; sửa bên đó thì sửa cả đây.
   */
  static final int ON_TIME_MIN_ORDERS = 3;

  private static final String BY_STATUS =
      "SELECT status, count(*) AS total FROM service_orders GROUP BY status";

  /**
   * Mọi số đếm trong một lượt quét.
   *
   * <p>{@code due_count}, {@code on_time_count}: BR-43, chép điều kiện từ câu {@code ON_TIME} của
   * {@code LabPerformanceReader}, thay cửa sổ 90 ngày của một lab bằng kỳ {@code [from, to)} của
   * toàn sàn.
   *
   * <p>Nguồn huỷ: lab từ chối ghi {@code rejection_reason}; khách huỷ ghi {@code
   * cancelled_by_account_id} là chính khách; hệ thống huỷ để {@code cancelled_by_account_id} null.
   *
   * <p>{@code overdue_now}: cùng điều kiện với {@code AdminOrderListReader}.
   *
   * <p>{@code labs_overdue_scan_deletion}: BR-65, cùng điều kiện với {@code overdueOnly} của {@code
   * GET /admin/scan-copy-deletions}.
   */
  private static final String COUNTERS =
      """
      SELECT
        count(*) FILTER (WHERE created_at >= :from AND created_at < :to) AS created_count,
        count(*) FILTER (WHERE status = 'CLOSED'
                           AND closed_at >= :from AND closed_at < :to) AS closed_count,
        count(*) FILTER (WHERE status = 'CANCELLED'
                           AND cancelled_at >= :from AND cancelled_at < :to) AS cancelled_count,
        count(*) FILTER (WHERE status = 'CANCELLED'
                           AND cancelled_at >= :from AND cancelled_at < :to
                           AND rejection_reason IS NOT NULL) AS rejected_count,
        count(*) FILTER (WHERE status = 'CANCELLED'
                           AND cancelled_at >= :from AND cancelled_at < :to
                           AND rejection_reason IS NULL
                           AND cancelled_by_account_id = photographer_account_id)
                           AS customer_cancelled_count,
        count(*) FILTER (WHERE status IN ('IN_PROCESSING', 'AWAITING_MACHINE_ASSIGNMENT')
                           AND promised_return_at < :now) AS overdue_now,
        count(*) FILTER (WHERE status <> 'CANCELLED'
                           AND promised_return_at >= :from AND promised_return_at < :to
                           AND (promised_return_at <= :now OR delivered_at IS NOT NULL))
                           AS due_count,
        count(*) FILTER (WHERE status <> 'CANCELLED'
                           AND promised_return_at >= :from AND promised_return_at < :to
                           AND delivered_at <= promised_return_at) AS on_time_count,
        avg(extract(epoch FROM (delivered_at - accepted_at)) / 3600)
          FILTER (WHERE delivered_at >= :from AND delivered_at < :to) AS turnaround_hours,
        (SELECT count(DISTINCT film_lab_id) FROM scan_copy_deletions
          WHERE confirmed_at IS NULL AND due_at < :scanDeletionFlagBefore)
          AS labs_overdue_scan_deletion
      FROM service_orders
      """;

  private static final String TOP_LABS =
      """
      SELECT l.id, l.lab_name, count(*) AS closed_orders
      FROM service_orders o
      JOIN film_labs l ON l.id = o.film_lab_id
      WHERE o.status = 'CLOSED' AND o.closed_at >= :from AND o.closed_at < :to
      GROUP BY l.id, l.lab_name
      ORDER BY closed_orders DESC, l.id
      LIMIT 5
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  OrderKpiResponse read(Instant from, Instant to, Instant now) {
    MapSqlParameterSource params =
        new MapSqlParameterSource("from", Timestamp.from(from))
            .addValue("to", Timestamp.from(to))
            .addValue("now", Timestamp.from(now))
            .addValue(
                "scanDeletionFlagBefore",
                Timestamp.from(now.minus(ScanCopyDeletionService.FLAG_AFTER)));
    Map<ServiceOrderStatus, Long> byStatus = byStatus();
    List<TopLabResponse> topLabs =
        jdbcTemplate.query(
            TOP_LABS,
            params,
            (rs, row) ->
                new TopLabResponse(
                    rs.getLong("id"), rs.getString("lab_name"), rs.getLong("closed_orders")));
    return jdbcTemplate.queryForObject(
        COUNTERS, params, (rs, row) -> toResponse(rs, byStatus, topLabs));
  }

  private Map<ServiceOrderStatus, Long> byStatus() {
    Map<ServiceOrderStatus, Long> result = new EnumMap<>(ServiceOrderStatus.class);
    for (ServiceOrderStatus status : ServiceOrderStatus.values()) {
      result.put(status, 0L);
    }
    jdbcTemplate.query(
        BY_STATUS,
        rs -> {
          result.put(ServiceOrderStatus.valueOf(rs.getString("status")), rs.getLong("total"));
        });
    return result;
  }

  private static OrderKpiResponse toResponse(
      ResultSet rs, Map<ServiceOrderStatus, Long> byStatus, List<TopLabResponse> topLabs)
      throws SQLException {
    long cancelled = rs.getLong("cancelled_count");
    long byLab = rs.getLong("rejected_count");
    long byCustomer = rs.getLong("customer_cancelled_count");
    BigDecimal turnaround = rs.getBigDecimal("turnaround_hours");
    return new OrderKpiResponse(
        byStatus,
        rs.getLong("created_count"),
        rs.getLong("closed_count"),
        new CancelledOrdersResponse(cancelled, byLab, byCustomer, cancelled - byLab - byCustomer),
        rs.getLong("overdue_now"),
        onTimeRate(rs.getLong("due_count"), rs.getLong("on_time_count")),
        turnaround == null ? null : turnaround.setScale(1, RoundingMode.HALF_UP).doubleValue(),
        rs.getLong("labs_overdue_scan_deletion"),
        topLabs);
  }

  /** BR-43: 0..1 làm tròn 2 chữ số, như {@code LabPerformanceReader#onTimeRate}. */
  static Double onTimeRate(long dueCount, long onTimeCount) {
    if (dueCount < ON_TIME_MIN_ORDERS) {
      return null;
    }
    return BigDecimal.valueOf(onTimeCount)
        .divide(BigDecimal.valueOf(dueCount), 2, RoundingMode.HALF_UP)
        .doubleValue();
  }
}
