package com.fa26se088.filmlink.service.order.impl;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Truy vấn chỉ đọc kiểm tra đơn hàng có vận đơn ở trạng thái {@code LOST} hay không.
 *
 * <p>Dùng bởi {@link ServiceOrderSuspensionListener} (tầng 3) để ngăn việc mở khoá tài khoản tự
 * động khôi phục đơn đang bị {@code SUSPENDED} do thất lạc hàng (va chạm P02 ↔ P06). Không import
 * tầng trên hay repository của domain khác.
 */
@Component
@RequiredArgsConstructor
class OrderShipmentStatusReader {

  private static final String SQL_HAS_LOST_SHIPMENT =
      """
      SELECT EXISTS (
          SELECT 1
          FROM shipments
          WHERE service_order_id = :orderId
            AND status = 'LOST'
      )
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  boolean hasLostShipment(Long orderId) {
    Boolean exists =
        jdbcTemplate.queryForObject(SQL_HAS_LOST_SHIPMENT, Map.of("orderId", orderId), Boolean.class);
    return Boolean.TRUE.equals(exists);
  }
}
