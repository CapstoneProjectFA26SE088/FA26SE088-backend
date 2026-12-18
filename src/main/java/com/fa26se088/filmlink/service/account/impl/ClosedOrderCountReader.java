package com.fa26se088.filmlink.service.account.impl;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC10: số đơn đã {@code CLOSED} của người nộp hồ sơ Expert.
 *
 * <p>Bảng {@code service_orders} thuộc domain order (tầng 3), account (tầng 0) không được inject
 * service của order. Theo mẫu {@code LabPerformanceReader}, ở đây chỉ <b>đọc</b> bằng SQL.
 */
@Component
@RequiredArgsConstructor
class ClosedOrderCountReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /** Tài khoản chưa có đơn CLOSED thì không có trong kết quả. */
  Map<Long, Long> countByPhotographers(Collection<Long> accountIds) {
    Map<Long, Long> result = new HashMap<>();
    if (!accountIds.isEmpty()) {
      jdbcTemplate.query(
          """
          SELECT photographer_account_id, count(*) AS total
          FROM service_orders
          WHERE photographer_account_id IN (:ids) AND status = 'CLOSED'
          GROUP BY photographer_account_id
          """,
          new MapSqlParameterSource("ids", accountIds),
          rs -> {
            result.put(rs.getLong("photographer_account_id"), rs.getLong("total"));
          });
    }
    return result;
  }
}
