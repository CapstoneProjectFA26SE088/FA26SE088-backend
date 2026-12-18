package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.request.SearchAdminOrderRequest;
import com.fa26se088.filmlink.dto.order.response.AdminOrderLabBriefResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderPhotographerResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderSummaryResponse;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC56 (N-11): danh sách đơn của Admin. Luôn hai câu SQL (đếm, lấy trang) dù trang có bao nhiêu
 * đơn.
 *
 * <p>Ô tìm kiếm lọc theo email / tên Photographer nên phải join {@code user_accounts} ngay trong
 * câu phân trang; không làm được bằng service của account. Theo mẫu {@code LabPerformanceReader}, ở
 * đây chỉ <b>đọc</b> bằng SQL.
 */
@Component
@RequiredArgsConstructor
class AdminOrderListReader {

  /** Đơn quá hạn trả. KPI {@code overdueNow} (domain dashboard) dùng cùng điều kiện. */
  private static final String OVERDUE =
      "(o.status IN ('IN_PROCESSING', 'AWAITING_MACHINE_ASSIGNMENT')"
          + " AND o.promised_return_at IS NOT NULL AND o.promised_return_at < :now)";

  private static final String FROM =
      """
      FROM service_orders o
      JOIN film_labs l ON l.id = o.film_lab_id
      JOIN user_accounts a ON a.id = o.photographer_account_id
      WHERE true
      """;

  private static final String COLUMNS =
      """
      SELECT o.id, o.order_code, o.status, o.payment_method, o.service_tier,
             o.estimated_total_vnd, o.final_total_vnd, o.created_at, o.promised_return_at,
             o.film_lab_id, l.lab_name,
             o.photographer_account_id, a.full_name, a.email,
             (SELECT count(*) FROM film_rolls r WHERE r.service_order_id = o.id) AS roll_count,
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Page<AdminOrderSummaryResponse> search(
      SearchAdminOrderRequest request, Pageable pageable, Instant now) {
    MapSqlParameterSource params =
        new MapSqlParameterSource("now", Timestamp.from(now))
            .addValue("limit", pageable.getPageSize())
            .addValue("offset", pageable.getOffset());
    String filtered = FROM + conditions(request, params);

    Long total = jdbcTemplate.queryForObject("SELECT count(*) " + filtered, params, Long.class);
    List<AdminOrderSummaryResponse> rows =
        jdbcTemplate.query(
            COLUMNS
                + OVERDUE
                + " AS overdue "
                + filtered
                + orderBy(request.sort())
                + " LIMIT :limit OFFSET :offset",
            params,
            (rs, row) -> toSummary(rs));
    return new PageImpl<>(rows, pageable, Objects.requireNonNull(total));
  }

  private static String conditions(SearchAdminOrderRequest request, MapSqlParameterSource params) {
    StringBuilder sql = new StringBuilder();
    List<String> statuses =
        request.status() == null
            ? List.of()
            : request.status().stream().filter(Objects::nonNull).map(Enum::name).toList();
    if (!statuses.isEmpty()) {
      sql.append(" AND o.status IN (:statuses)");
      params.addValue("statuses", statuses);
    }
    if (request.labId() != null) {
      sql.append(" AND o.film_lab_id = :labId");
      params.addValue("labId", request.labId());
    }
    if (request.q() != null) {
      sql.append(
          " AND (lower(o.order_code) LIKE :q ESCAPE '!' OR lower(a.email) LIKE :q ESCAPE '!'"
              + " OR lower(a.full_name) LIKE :q ESCAPE '!')");
      params.addValue("q", containsPattern(request.q()));
    }
    if (request.from() != null) {
      sql.append(" AND o.created_at >= :from");
      params.addValue("from", Timestamp.from(request.from()));
    }
    if (request.to() != null) {
      sql.append(" AND o.created_at < :to");
      params.addValue("to", Timestamp.from(request.to()));
    }
    if (Boolean.TRUE.equals(request.overdueOnly())) {
      sql.append(" AND ").append(OVERDUE);
    }
    return sql.toString();
  }

  /** CR-02: {@code id} để thứ tự ổn định giữa các trang. */
  private static String orderBy(String sort) {
    return SearchAdminOrderRequest.SORT_PROMISED_RETURN_AT.equals(sort)
        ? " ORDER BY o.promised_return_at ASC NULLS LAST, o.id DESC"
        : " ORDER BY o.created_at DESC, o.id DESC";
  }

  /** Ký tự đại diện của LIKE do người dùng gõ được coi là ký tự thường. */
  private static String containsPattern(String q) {
    String escaped =
        q.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    return "%" + escaped + "%";
  }

  private static AdminOrderSummaryResponse toSummary(ResultSet rs) throws SQLException {
    return new AdminOrderSummaryResponse(
        rs.getLong("id"),
        rs.getString("order_code"),
        ServiceOrderStatus.valueOf(rs.getString("status")),
        new AdminOrderLabBriefResponse(rs.getLong("film_lab_id"), rs.getString("lab_name")),
        new AdminOrderPhotographerResponse(
            rs.getLong("photographer_account_id"),
            rs.getString("full_name"),
            rs.getString("email")),
        PaymentMethod.valueOf(rs.getString("payment_method")),
        ServiceTier.valueOf(rs.getString("service_tier")),
        rs.getLong("roll_count"),
        rs.getLong("estimated_total_vnd"),
        rs.getObject("final_total_vnd", Long.class),
        rs.getTimestamp("created_at").toInstant(),
        instant(rs.getTimestamp("promised_return_at")),
        rs.getBoolean("overdue"));
  }

  private static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }
}
