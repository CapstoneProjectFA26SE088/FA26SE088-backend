package com.fa26se088.filmlink.service.lab.impl;

import com.fa26se088.filmlink.dto.lab.response.LabCustomerOrderResponse;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerResponse;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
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
 * UC14: khách đã đặt đơn tại lab và lịch sử đơn của họ. Mỗi trang luôn hai câu SQL (đếm, lấy
 * trang).
 *
 * <p>Bảng {@code service_orders}, {@code film_rolls} (order, tầng 3) cao hơn {@code lab} (tầng 1),
 * nên theo mẫu {@link LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL. BR-44: mọi câu đều lọc
 * theo lab; từ {@code user_accounts} chỉ lấy tên và trạng thái khoá, không lấy email hay số điện
 * thoại.
 */
@Component
@RequiredArgsConstructor
class LabCustomerReader {

  /** Giá của đơn {@code o}: giá chốt, chưa chốt thì giá tạm tính. */
  private static final String ORDER_VALUE = "coalesce(o.final_total_vnd, o.estimated_total_vnd)";

  private static final String CUSTOMERS =
      """
      FROM user_accounts a
      JOIN (SELECT o.photographer_account_id AS account_id,
                   count(*) AS order_count,
                   coalesce(sum(%s) FILTER (WHERE o.status <> 'CANCELLED'), 0) AS total_value_vnd,
                   max(o.created_at) AS last_order_at,
                   (array_agg(o.customer_phone ORDER BY o.created_at DESC, o.id DESC))[1]
                     AS contact_phone
              FROM service_orders o
             WHERE o.film_lab_id = :labId
             GROUP BY o.photographer_account_id) c ON c.account_id = a.id
      """
          .formatted(ORDER_VALUE);

  /** Chỉ chọn khách khớp; số đơn và tổng tiền vẫn tính trên mọi đơn của khách tại lab. */
  private static final String MATCHES_QUERY =
      """
      WHERE (lower(a.full_name) LIKE :q ESCAPE '!'
         OR EXISTS (SELECT 1 FROM service_orders s
                     WHERE s.film_lab_id = :labId
                       AND s.photographer_account_id = a.id
                       AND lower(s.order_code) LIKE :q ESCAPE '!'))
      """;

  private static final String CUSTOMER_PAGE =
      """
      SELECT a.id, a.full_name, a.status = 'LOCKED' AS locked,
             c.order_count, c.total_value_vnd, c.last_order_at, c.contact_phone
      %s ORDER BY c.last_order_at DESC, a.id DESC LIMIT :limit OFFSET :offset
      """;

  private static final String ORDERS =
      " FROM service_orders o"
          + " WHERE o.film_lab_id = :labId AND o.photographer_account_id = :accountId";

  private static final String ORDER_PAGE =
      "SELECT o.id, o.order_code, o.status, o.created_at, "
          + ORDER_VALUE
          + " AS total_vnd,"
          + " (SELECT count(*) FROM film_rolls r WHERE r.service_order_id = o.id) AS roll_count"
          + ORDERS
          + " ORDER BY o.created_at DESC, o.id DESC LIMIT :limit OFFSET :offset";

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /** {@code q} khớp tên khách hoặc mã một đơn tại lab; {@code null} = mọi khách. */
  Page<LabCustomerResponse> findCustomers(Long filmLabId, String q, Pageable pageable) {
    MapSqlParameterSource params = pageParams(filmLabId, pageable);
    String filtered = CUSTOMERS;
    if (q != null) {
      filtered += MATCHES_QUERY;
      params.addValue("q", containsPattern(q));
    }

    List<LabCustomerResponse> rows =
        jdbcTemplate.query(
            CUSTOMER_PAGE.formatted(filtered),
            params,
            (rs, row) ->
                new LabCustomerResponse(
                    rs.getLong("id"),
                    rs.getString("full_name"),
                    rs.getLong("order_count"),
                    rs.getLong("total_value_vnd"),
                    rs.getTimestamp("last_order_at").toInstant(),
                    rs.getBoolean("locked"),
                    rs.getString("contact_phone")));
    return new PageImpl<>(rows, pageable, count(filtered, params));
  }

  Page<LabCustomerOrderResponse> findOrders(
      Long filmLabId, Long customerAccountId, Pageable pageable) {
    MapSqlParameterSource params =
        pageParams(filmLabId, pageable).addValue("accountId", customerAccountId);
    List<LabCustomerOrderResponse> rows =
        jdbcTemplate.query(
            ORDER_PAGE,
            params,
            (rs, row) ->
                new LabCustomerOrderResponse(
                    rs.getLong("id"),
                    rs.getString("order_code"),
                    ServiceOrderStatus.valueOf(rs.getString("status")),
                    rs.getTimestamp("created_at").toInstant(),
                    rs.getLong("roll_count"),
                    rs.getLong("total_vnd")));
    return new PageImpl<>(rows, pageable, count(ORDERS, params));
  }

  private long count(String from, MapSqlParameterSource params) {
    return Objects.requireNonNull(
        jdbcTemplate.queryForObject("SELECT count(*) " + from, params, Long.class));
  }

  private static MapSqlParameterSource pageParams(Long filmLabId, Pageable pageable) {
    return new MapSqlParameterSource("labId", filmLabId)
        .addValue("limit", pageable.getPageSize())
        .addValue("offset", pageable.getOffset());
  }

  /** Ký tự đại diện của LIKE do người dùng gõ được coi là ký tự thường. */
  static String containsPattern(String q) {
    String escaped =
        q.toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_");
    return "%" + escaped + "%";
  }
}
