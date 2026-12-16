package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Đọc đơn để kiểm điều kiện đánh giá (UC37, BR-33).
 *
 * <p>Bảng {@code service_orders} thuộc domain order, cùng tầng 3 với community, nên community không
 * inject service của order. Theo mẫu {@code LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL,
 * không ghi, không khoá dòng.
 */
@Component
@RequiredArgsConstructor
class ReviewableOrderReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /** Đơn {@code orderId} chỉ khi thuộc {@code photographerAccountId}; khác thì rỗng. */
  Optional<ReviewableOrder> findOwned(Long orderId, Long photographerAccountId) {
    return jdbcTemplate
        .query(
            """
            SELECT id, order_code, film_lab_id, status
            FROM service_orders
            WHERE id = :id AND photographer_account_id = :accountId
            """,
            new MapSqlParameterSource("id", orderId).addValue("accountId", photographerAccountId),
            (rs, row) ->
                new ReviewableOrder(
                    rs.getLong("id"),
                    rs.getString("order_code"),
                    rs.getLong("film_lab_id"),
                    ServiceOrderStatus.valueOf(rs.getString("status"))))
        .stream()
        .findFirst();
  }

  /** Mã đơn theo id, một truy vấn cho cả trang đánh giá. */
  Map<Long, String> findOrderCodes(Collection<Long> orderIds) {
    Map<Long, String> result = new HashMap<>();
    if (!orderIds.isEmpty()) {
      jdbcTemplate.query(
          "SELECT id, order_code FROM service_orders WHERE id IN (:ids)",
          new MapSqlParameterSource("ids", orderIds),
          rs -> {
            result.put(rs.getLong("id"), rs.getString("order_code"));
          });
    }
    return result;
  }

  record ReviewableOrder(Long id, String orderCode, Long filmLabId, ServiceOrderStatus status) {}
}
