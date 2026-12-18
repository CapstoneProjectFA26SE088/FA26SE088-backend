package com.fa26se088.filmlink.service.archive.impl;

import com.fa26se088.filmlink.entity.archive.enums.ScanCopyDeletionState;
import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC75: nghĩa vụ xoá bản sao scan kèm dữ liệu đơn, lab và khiếu nại.
 *
 * <p>{@code service_orders}, {@code film_rolls} (tầng 3) và {@code complaints} (tầng 4) ở trên
 * archive nên không inject service của các domain đó. Theo mẫu {@code ReviewableOrderReader}, ở đây
 * chỉ <b>đọc</b> bằng SQL, không khoá dòng.
 */
@Component
@RequiredArgsConstructor
class ScanCopyDeletionReader {

  /** BR-25: khiếu nại của đơn chưa có kết luận. */
  private static final String OPEN_COMPLAINT =
      "EXISTS (SELECT 1 FROM complaints c"
          + " WHERE c.service_order_id = o.id AND c.status <> 'RESOLVED')";

  /**
   * Đơn đã giao scan. Đơn {@code SUSPENDED} (BR-36) xét theo trạng thái trước khi tạm dừng. Không
   * dựa vào {@code archive_rolls.delivered_at}: cột này có giá trị tạm từ lúc lab gửi link.
   */
  private static final String WITHOUT_OBLIGATION =
      """
      SELECT o.id, o.film_lab_id, min(a.delivered_at) AS delivered_at
      FROM service_orders o
      JOIN film_rolls r ON r.service_order_id = o.id AND r.status = 'RECEIVED'
      JOIN archive_rolls a ON a.film_roll_id = r.id
      WHERE coalesce(o.status_before_suspension, o.status)
              IN ('READY_FOR_HANDOVER', 'AWAITING_TOP_UP', 'DELIVERED', 'CLOSED')
        AND NOT EXISTS (SELECT 1 FROM scan_copy_deletions d WHERE d.service_order_id = o.id)
      GROUP BY o.id, o.film_lab_id
      ORDER BY o.id
      """;

  private static final String REMINDERS =
      """
      SELECT d.id, d.due_at, o.order_code, l.owner_account_id
      FROM scan_copy_deletions d
      JOIN service_orders o ON o.id = d.service_order_id
      JOIN film_labs l ON l.id = d.film_lab_id
      WHERE d.confirmed_at IS NULL AND d.due_at < :now
        AND (d.last_reminded_at IS NULL OR d.last_reminded_at < :startOfDay)
        AND NOT
      """
          + OPEN_COMPLAINT
          + " ORDER BY d.due_at, d.id";

  private static final String FROM =
      """
      FROM scan_copy_deletions d
      JOIN service_orders o ON o.id = d.service_order_id
      JOIN film_labs l ON l.id = d.film_lab_id
      WHERE true
      """;

  private static final String COLUMNS =
      """
      SELECT d.due_at, d.reminder_count, d.confirmed_at,
             o.id AS order_id, o.order_code, l.id AS lab_id, l.lab_name,
             (SELECT min(a.delivered_at) FROM film_rolls r
                JOIN archive_rolls a ON a.film_roll_id = r.id
               WHERE r.service_order_id = o.id AND r.status = 'RECEIVED') AS delivered_at,
             (SELECT count(*) FROM film_rolls r
                JOIN scan_files s ON s.film_roll_id = r.id AND s.is_current
                JOIN scan_usage_consents u ON u.scan_file_id = s.id
                 AND u.film_lab_id = d.film_lab_id AND u.revoked_at IS NULL
               WHERE r.service_order_id = o.id) AS sample_frames,
      """
          + OPEN_COMPLAINT
          + " AS open_complaint ";

  /** CR-02: {@code id} để thứ tự ổn định giữa các trang. */
  private static final String ORDER_BY = " ORDER BY d.due_at, d.id";

  private final NamedParameterJdbcTemplate jdbcTemplate;

  List<DeliveredOrder> findDeliveredOrdersWithoutObligation() {
    return jdbcTemplate.query(
        WITHOUT_OBLIGATION,
        (rs, row) ->
            new DeliveredOrder(
                rs.getLong("id"),
                rs.getLong("film_lab_id"),
                rs.getTimestamp("delivered_at").toInstant()));
  }

  List<Reminder> findReminders(Instant now, Instant startOfDay) {
    return jdbcTemplate.query(
        REMINDERS,
        new MapSqlParameterSource("now", Timestamp.from(now))
            .addValue("startOfDay", Timestamp.from(startOfDay)),
        (rs, row) ->
            new Reminder(
                rs.getLong("id"),
                rs.getTimestamp("due_at").toInstant(),
                rs.getString("order_code"),
                rs.getLong("owner_account_id")));
  }

  /** {@code filmLabId} null = mọi lab. */
  Page<DeletionRow> search(
      Long filmLabId, ScanCopyDeletionState state, Instant now, Pageable pageable) {
    MapSqlParameterSource params =
        new MapSqlParameterSource("now", Timestamp.from(now))
            .addValue("flagBefore", Timestamp.from(now.minus(ScanCopyDeletionService.FLAG_AFTER)))
            .addValue("labId", filmLabId)
            .addValue("limit", pageable.getPageSize())
            .addValue("offset", pageable.getOffset());
    String filtered =
        FROM + (filmLabId == null ? "" : " AND d.film_lab_id = :labId") + condition(state);
    Long total = jdbcTemplate.queryForObject("SELECT count(*) " + filtered, params, Long.class);
    List<DeletionRow> rows =
        jdbcTemplate.query(
            COLUMNS + filtered + ORDER_BY + " LIMIT :limit OFFSET :offset",
            params,
            (rs, row) -> toRow(rs));
    return new PageImpl<>(rows, pageable, Objects.requireNonNull(total));
  }

  List<DeletionRow> findByOrders(Collection<Long> orderIds) {
    return jdbcTemplate.query(
        COLUMNS + FROM + " AND d.service_order_id IN (:orderIds)" + ORDER_BY,
        new MapSqlParameterSource("orderIds", orderIds),
        (rs, row) -> toRow(rs));
  }

  /** Đơn trong {@code orderIds} thuộc {@code filmLabId}, theo id; đơn của lab khác thì không có. */
  Map<Long, LabOrder> findLabOrders(Long filmLabId, Collection<Long> orderIds) {
    Map<Long, LabOrder> result = new HashMap<>();
    jdbcTemplate.query(
        "SELECT o.id, o.order_code, "
            + OPEN_COMPLAINT
            + " AS open_complaint FROM service_orders o"
            + " WHERE o.film_lab_id = :labId AND o.id IN (:orderIds)",
        new MapSqlParameterSource("labId", filmLabId).addValue("orderIds", orderIds),
        rs -> {
          result.put(
              rs.getLong("id"),
              new LabOrder(rs.getString("order_code"), rs.getBoolean("open_complaint")));
        });
    return result;
  }

  private static String condition(ScanCopyDeletionState state) {
    return switch (state) {
      case DUE -> " AND d.confirmed_at IS NULL AND d.due_at <= :now AND d.due_at >= :flagBefore";
      case OVERDUE -> " AND d.confirmed_at IS NULL AND d.due_at < :flagBefore";
      case CONFIRMED -> " AND d.confirmed_at IS NOT NULL";
      case ALL -> "";
    };
  }

  private static DeletionRow toRow(ResultSet rs) throws SQLException {
    return new DeletionRow(
        rs.getLong("order_id"),
        rs.getString("order_code"),
        rs.getLong("lab_id"),
        rs.getString("lab_name"),
        instant(rs.getTimestamp("delivered_at")),
        rs.getTimestamp("due_at").toInstant(),
        rs.getInt("reminder_count"),
        instant(rs.getTimestamp("confirmed_at")),
        rs.getLong("sample_frames"),
        rs.getBoolean("open_complaint"));
  }

  private static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }

  record DeliveredOrder(Long orderId, Long filmLabId, Instant deliveredAt) {}

  record Reminder(Long deletionId, Instant dueAt, String orderCode, Long ownerAccountId) {}

  record LabOrder(String orderCode, boolean openComplaint) {}

  record DeletionRow(
      Long orderId,
      String orderCode,
      Long labId,
      String labName,
      Instant deliveredAt,
      Instant dueAt,
      int reminderCount,
      Instant confirmedAt,
      long sampleFrames,
      boolean openComplaint) {}
}
