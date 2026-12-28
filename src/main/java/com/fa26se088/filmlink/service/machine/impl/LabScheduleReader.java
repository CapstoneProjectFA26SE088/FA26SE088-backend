package com.fa26se088.filmlink.service.machine.impl;

import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC73: phân bổ công suất của lab kèm mã đơn, ngày hẹn trả và nguy cơ trễ hẹn.
 *
 * <p>Bảng {@code service_orders} (order, tầng 3) cao hơn {@code machine} (tầng 2), nên theo mẫu
 * {@code LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL. Cả khoảng ngày lấy bằng một câu.
 */
@Component
@RequiredArgsConstructor
class LabScheduleReader {

  private static final String ALLOCATIONS =
      """
      SELECT al.work_date, al.film_process_id, al.film_format_id, al.service_tier, al.roll_count,
             o.id AS order_id, o.order_code, o.promised_return_at,
             o.status = 'IN_PROCESSING' AS in_processing,
      """
          + OrderDeadlineReader.AT_RISK
          + """
       AS at_risk
      FROM order_capacity_allocations al
      JOIN service_orders o ON o.id = al.service_order_id
      WHERE al.film_lab_id = :labId
        AND al.work_date BETWEEN :from AND :to
        AND (:processId IS NULL OR al.film_process_id = :processId)
        AND (:formatId IS NULL OR al.film_format_id = :formatId)
      ORDER BY al.work_date, CASE al.service_tier WHEN 'EXPRESS' THEN 0 ELSE 1 END,
               al.order_received_at, o.id, al.film_process_id, al.film_format_id
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /**
   * Một dòng phân bổ của đơn.
   *
   * @param inProcessing đơn đang xử lý; chỉ các đơn này bị dời lịch khi máy gặp sự cố (UH-51)
   * @param atRisk đơn có nguy cơ trễ hẹn theo đúng định nghĩa của job nhắc hạn (UH-14)
   */
  record ScheduledWork(
      LocalDate workDate,
      Long filmProcessId,
      Long filmFormatId,
      ServiceTier serviceTier,
      int rollCount,
      Long orderId,
      String orderCode,
      Instant promisedReturnAt,
      boolean inProcessing,
      boolean atRisk) {}

  /** Tính cả {@code from} và {@code to}; {@code processId}, {@code formatId} null = không lọc. */
  List<ScheduledWork> findScheduledWork(
      Long filmLabId, LocalDate from, LocalDate to, Long processId, Long formatId, Instant now) {
    return jdbcTemplate.query(
        ALLOCATIONS,
        OrderDeadlineReader.deadlineParams(now)
            .addValue("labId", filmLabId)
            .addValue("from", from)
            .addValue("to", to)
            .addValue("processId", processId, Types.BIGINT)
            .addValue("formatId", formatId, Types.BIGINT),
        (rs, row) -> {
          Timestamp promisedReturnAt = rs.getTimestamp("promised_return_at");
          return new ScheduledWork(
              rs.getObject("work_date", LocalDate.class),
              rs.getLong("film_process_id"),
              rs.getLong("film_format_id"),
              ServiceTier.valueOf(rs.getString("service_tier")),
              rs.getInt("roll_count"),
              rs.getLong("order_id"),
              rs.getString("order_code"),
              promisedReturnAt == null ? null : promisedReturnAt.toInstant(),
              rs.getBoolean("in_processing"),
              rs.getBoolean("at_risk"));
        });
  }
}
