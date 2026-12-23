package com.fa26se088.filmlink.service.delivery.impl;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * SQL reader chỉ đọc trong domain {@code delivery} (tầng 2) tra cứu thông tin liên hệ của đơn dịch
 * vụ (để gửi thông báo webhook mà không inject ngược domain {@code order} tầng 3) và truy vấn phân
 * trang vận đơn cho Admin.
 */
@Component
@RequiredArgsConstructor
class ShipmentOrderContactReader {

  private final NamedParameterJdbcTemplate jdbc;

  Optional<OrderContact> findOrderContact(Long serviceOrderId) {
    if (serviceOrderId == null) {
      return Optional.empty();
    }
    List<OrderContact> rows =
        jdbc.query(
            """
            SELECT o.id AS order_id,
                   o.order_code,
                   o.photographer_account_id,
                   o.film_lab_id,
                   l.owner_account_id AS lab_owner_account_id
            FROM service_orders o
            JOIN film_labs l ON l.id = o.film_lab_id
            WHERE o.id = :orderId
            """,
            new MapSqlParameterSource("orderId", serviceOrderId),
            (rs, rowNum) ->
                new OrderContact(
                    rs.getLong("order_id"),
                    rs.getString("order_code"),
                    rs.getLong("photographer_account_id"),
                    rs.getLong("film_lab_id"),
                    rs.getLong("lab_owner_account_id")));
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
  }

  Page<Long> findAdminShipmentIds(
      ShipmentStatus status, ShipmentIntegrationMode integrationMode, Long labId, Pageable pageable) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    MapSqlParameterSource params = new MapSqlParameterSource();
    if (status != null) {
      where.append(" AND s.status = :status ");
      params.addValue("status", status.name());
    }
    if (integrationMode != null) {
      where.append(" AND s.integration_mode = :mode ");
      params.addValue("mode", integrationMode.name());
    }
    if (labId != null) {
      where.append(" AND o.film_lab_id = :labId ");
      params.addValue("labId", labId);
    }

    String fromJoin = " FROM shipments s LEFT JOIN service_orders o ON o.id = s.service_order_id ";
    Long total =
        jdbc.queryForObject("SELECT COUNT(*) " + fromJoin + where, params, Long.class);
    long totalCount = total != null ? total : 0L;
    if (totalCount == 0L) {
      return new PageImpl<>(List.of(), pageable, 0L);
    }

    params.addValue("limit", pageable.getPageSize());
    params.addValue("offset", pageable.getOffset());
    List<Long> ids =
        jdbc.queryForList(
            "SELECT s.id "
                + fromJoin
                + where
                + " ORDER BY s.created_at DESC, s.id DESC LIMIT :limit OFFSET :offset",
            params,
            Long.class);
    return new PageImpl<>(ids, pageable, totalCount);
  }

  record OrderContact(
      Long orderId,
      String orderCode,
      Long photographerAccountId,
      Long filmLabId,
      Long labOwnerAccountId) {}
}
