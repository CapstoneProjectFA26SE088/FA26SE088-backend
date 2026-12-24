package com.fa26se088.filmlink.service.order.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * BR-24 / UC51: kiểm tra đơn dịch vụ có khiếu nại đang mở ({@code status <> 'RESOLVED'}) hay không
 * trước khi tự động đóng đơn.
 *
 * <p>Domain {@code order} ở tầng 3 không inject service/repository của {@code moderation} (tầng 4);
 * chỉ đọc trực tiếp qua SQL theo mẫu {@code OrderShipmentStatusReader}.
 */
@Component
@RequiredArgsConstructor
class OrderComplaintStatusReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  boolean hasOpenComplaint(Long serviceOrderId) {
    Boolean exists =
        jdbcTemplate.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM complaints
                WHERE service_order_id = :orderId AND status <> 'RESOLVED'
            )
            """,
            new MapSqlParameterSource("orderId", serviceOrderId),
            Boolean.class);
    return Boolean.TRUE.equals(exists);
  }
}
