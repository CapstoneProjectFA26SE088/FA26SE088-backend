package com.fa26se088.filmlink.service.machine.impl;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Số liệu ngoài domain machine mà luồng đổi lịch cần (UC72, BR-62, UH-53): người nhận thông báo
 * của đơn, công đoạn tráng, danh sách Admin.
 *
 * <p>Bảng {@code service_orders}, {@code processing_stage_records} (order, tầng 3) cao hơn {@code
 * machine} (tầng 2), nên theo mẫu {@code LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL, không
 * ghi, không gọi service tầng trên.
 */
@Component
@RequiredArgsConstructor
class ScheduleChangeReader {

  /** Mã đơn, Photographer và chủ lab của đơn. */
  record OrderParties(String orderCode, Long photographerAccountId, Long labOwnerAccountId) {}

  private static final String ORDER_PARTIES =
      """
      SELECT o.order_code, o.photographer_account_id, l.owner_account_id
      FROM service_orders o
      JOIN film_labs l ON l.id = o.film_lab_id
      WHERE o.id = :orderId
      """;

  /**
   * Công đoạn hiện tại = dòng ghi gần nhất (Admin lùi công đoạn cũng là một dòng mới, UC24). Thứ
   * tự RECEIVED → DEVELOPING → … nên mọi công đoạn khác {@code RECEIVED} nghĩa là đã bắt đầu
   * tráng.
   */
  private static final String CURRENT_STAGE =
      """
      SELECT stage
      FROM processing_stage_records
      WHERE service_order_id = :orderId
      ORDER BY recorded_at DESC, id DESC
      LIMIT 1
      """;

  private static final String AUTO_ACCEPTED =
      """
      SELECT EXISTS (
        SELECT 1 FROM audit_logs
        WHERE action = 'SCHEDULE_CHANGE_AUTO_ACCEPTED'
          AND target_type = 'SCHEDULE_CHANGE'
          AND target_id = :changeId
          AND outcome = 'SUCCESS')
      """;

  private static final String ACTIVE_ADMINS =
      """
      SELECT id FROM user_accounts
      WHERE role = 'ADMIN' AND status = 'ACTIVE'
      ORDER BY id
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Optional<OrderParties> orderParties(Long serviceOrderId) {
    return jdbcTemplate
        .query(
            ORDER_PARTIES,
            new MapSqlParameterSource("orderId", serviceOrderId),
            (rs, i) ->
                new OrderParties(
                    rs.getString("order_code"),
                    rs.getLong("photographer_account_id"),
                    rs.getLong("owner_account_id")))
        .stream()
        .findFirst();
  }

  /** UH-53: lab đã ghi công đoạn {@code DEVELOPING} trở đi (và chưa bị Admin lùi về RECEIVED). */
  boolean developingStarted(Long serviceOrderId) {
    List<String> stages =
        jdbcTemplate.queryForList(
            CURRENT_STAGE, new MapSqlParameterSource("orderId", serviceOrderId), String.class);
    return !stages.isEmpty() && !"RECEIVED".equals(stages.getFirst());
  }

  /** UH-53: lượt đổi lịch này do job tự ghi {@code WAIT} (có audit SCHEDULE_CHANGE_AUTO_ACCEPTED). */
  boolean autoAccepted(Long scheduleChangeId) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            AUTO_ACCEPTED,
            new MapSqlParameterSource("changeId", scheduleChangeId),
            Boolean.class));
  }

  /** UC72: mọi tài khoản ADMIN đang ACTIVE. */
  List<Long> activeAdminIds() {
    return jdbcTemplate.queryForList(ACTIVE_ADMINS, new MapSqlParameterSource(), Long.class);
  }
}
