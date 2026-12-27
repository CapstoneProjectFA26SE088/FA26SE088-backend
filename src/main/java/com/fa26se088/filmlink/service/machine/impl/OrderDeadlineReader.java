package com.fa26se088.filmlink.service.machine.impl;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UH-14, BR-60: đơn quá ngày hẹn trả hoặc có nguy cơ trễ, và danh sách Admin cần báo.
 *
 * <p>Bảng {@code service_orders}, {@code processing_stage_records} (order, tầng 3) cao hơn {@code
 * machine} (tầng 2), nên theo mẫu {@code LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL, không
 * ghi, không gọi service tầng trên.
 */
@Component
@RequiredArgsConstructor
class OrderDeadlineReader {

  /** UH-14: còn từng này thời gian mà chưa tới công đoạn scan thì có nguy cơ trễ. */
  static final Duration AT_RISK_WINDOW = Duration.ofHours(24);

  /**
   * {@code OVERDUE}: đơn {@code o} còn chờ xếp máy hoặc đang xử lý mà đã qua ngày hẹn. Đơn tạm dừng
   * có status {@code SUSPENDED} nên không khớp.
   */
  private static final String OVERDUE =
      """
      (o.status IN ('AWAITING_MACHINE_ASSIGNMENT', 'IN_PROCESSING')
        AND o.promised_return_at < :now)
      """;

  /** Có ngày phân bổ máy (ngày làm việc, giờ Việt Nam) sau ngày hẹn trả của đơn {@code o}. */
  private static final String ALLOCATED_AFTER_PROMISE =
      """
      EXISTS (SELECT 1 FROM order_capacity_allocations a
               WHERE a.service_order_id = o.id
                 AND a.work_date
                       > (o.promised_return_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date)
      """;

  /**
   * {@code AT_RISK}: đơn {@code o} đang xử lý, chưa quá hạn, và (a) còn không quá {@link
   * #AT_RISK_WINDOW} mà công đoạn mới nhất vẫn trước {@code SCANNING}, hoặc (b) có phân bổ máy sau
   * ngày hẹn. Dùng chung cho lịch công suất của lab; tham số lấy từ {@link #deadlineParams}.
   */
  static final String AT_RISK =
      """
      (o.status = 'IN_PROCESSING'
        AND o.promised_return_at >= :now
        AND ((o.promised_return_at <= :atRiskUntil
               AND coalesce((SELECT s.stage FROM processing_stage_records s
                              WHERE s.service_order_id = o.id
                              ORDER BY s.recorded_at DESC, s.id DESC
                              LIMIT 1), 'RECEIVED')
                     IN ('RECEIVED', 'DEVELOPING', 'WASHING', 'DRYING'))
             OR
      """
          + ALLOCATED_AFTER_PROMISE
          + "))";

  private static final String LATE_ORDERS =
      "SELECT o.id, o.order_code, o.promised_return_at, l.owner_account_id, "
          + ALLOCATED_AFTER_PROMISE
          + " AS allocated_after_promise"
          + " FROM service_orders o JOIN film_labs l ON l.id = o.film_lab_id WHERE ";

  private static final String ORDER_BY = " ORDER BY o.promised_return_at, o.id";

  private static final String ACTIVE_ADMINS =
      "SELECT id FROM user_accounts WHERE role = 'ADMIN' AND status = 'ACTIVE' ORDER BY id";

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /**
   * Đơn cần để ý về ngày hẹn trả.
   *
   * @param allocatedAfterPromise có ngày phân bổ máy sau ngày hẹn trả
   */
  record DeadlineOrder(
      Long orderId,
      String orderCode,
      Instant promisedReturnAt,
      Long labOwnerAccountId,
      boolean allocatedAfterPromise) {}

  List<DeadlineOrder> findOverdue(Instant now) {
    return find(OVERDUE, now);
  }

  List<DeadlineOrder> findAtRisk(Instant now) {
    return find(AT_RISK, now);
  }

  /** Mọi tài khoản {@code ADMIN} đang {@code ACTIVE}. */
  List<Long> findActiveAdminIds() {
    return jdbcTemplate.queryForList(ACTIVE_ADMINS, new MapSqlParameterSource(), Long.class);
  }

  static MapSqlParameterSource deadlineParams(Instant now) {
    return new MapSqlParameterSource("now", Timestamp.from(now))
        .addValue("atRiskUntil", Timestamp.from(now.plus(AT_RISK_WINDOW)));
  }

  private List<DeadlineOrder> find(String condition, Instant now) {
    return jdbcTemplate.query(
        LATE_ORDERS + condition + ORDER_BY,
        deadlineParams(now),
        (rs, row) ->
            new DeadlineOrder(
                rs.getLong("id"),
                rs.getString("order_code"),
                rs.getTimestamp("promised_return_at").toInstant(),
                rs.getLong("owner_account_id"),
                rs.getBoolean("allocated_after_promise")));
  }
}
