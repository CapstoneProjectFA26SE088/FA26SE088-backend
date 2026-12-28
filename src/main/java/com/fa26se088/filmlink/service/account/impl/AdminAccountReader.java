package com.fa26se088.filmlink.service.account.impl;

import com.fa26se088.filmlink.dto.account.response.AdminAccountLabSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountSummaryResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import java.sql.Timestamp;
import java.time.Instant;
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
 * UC11: truy vấn chỉ đọc danh sách tài khoản, thông tin lab, số đơn đang mở và công nợ hoa hồng
 * của chủ lab.
 *
 * <p>Domain {@code account} ở tầng 0 không inject service tầng trên ({@code lab}, {@code order},
 * {@code payment}); chỉ đọc trực tiếp qua SQL theo mẫu {@code ClosedOrderCountReader}.
 */
@Component
@RequiredArgsConstructor
class AdminAccountReader {

  private static final List<String> OPEN_ORDER_STATUSES =
      List.of(
          "AWAITING_PAYMENT",
          "AWAITING_LAB_CONFIRMATION",
          "AWAITING_FILM",
          "AWAITING_MACHINE_ASSIGNMENT",
          "IN_PROCESSING",
          "AWAITING_TOP_UP",
          "READY_FOR_HANDOVER",
          "DELIVERED");

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Page<AdminAccountSummaryResponse> searchAccounts(
      String escapedPattern, UserAccountRole role, UserAccountStatus status, Pageable pageable) {
    StringBuilder where = new StringBuilder(" WHERE 1 = 1");
    MapSqlParameterSource params = new MapSqlParameterSource();

    if (escapedPattern != null) {
      where.append(
          " AND (LOWER(u.email) LIKE :q ESCAPE '\\'"
              + " OR LOWER(u.full_name) LIKE :q ESCAPE '\\'"
              + " OR LOWER(COALESCE(l.lab_name, '')) LIKE :q ESCAPE '\\')");
      params.addValue("q", escapedPattern);
    }
    if (role != null) {
      where.append(" AND u.role = :role");
      params.addValue("role", role.name());
    }
    if (status != null) {
      where.append(" AND u.status = :status");
      params.addValue("status", status.name());
    }

    String fromClause =
        " FROM user_accounts u LEFT JOIN film_labs l ON l.owner_account_id = u.id" + where;

    Long total = jdbcTemplate.queryForObject("SELECT COUNT(*)" + fromClause, params, Long.class);
    long totalElements = total != null ? total : 0L;
    if (totalElements == 0L) {
      return new PageImpl<>(List.of(), pageable, 0L);
    }

    params.addValue("limit", pageable.getPageSize());
    params.addValue("offset", pageable.getOffset());

    List<AdminAccountSummaryResponse> content =
        jdbcTemplate.query(
            """
            SELECT u.id, u.email, u.full_name, u.phone_number, u.role, u.status,
                   l.lab_name, u.locked_at, u.created_at
            """
                + fromClause
                + " ORDER BY u.created_at DESC, u.id DESC LIMIT :limit OFFSET :offset",
            params,
            (rs, rowNum) ->
                new AdminAccountSummaryResponse(
                    rs.getLong("id"),
                    rs.getString("email"),
                    rs.getString("full_name"),
                    rs.getString("phone_number"),
                    UserAccountRole.valueOf(rs.getString("role")),
                    UserAccountStatus.valueOf(rs.getString("status")),
                    rs.getString("lab_name"),
                    toInstant(rs.getTimestamp("locked_at")),
                    toInstant(rs.getTimestamp("created_at"))));

    return new PageImpl<>(content, pageable, totalElements);
  }

  Optional<AdminAccountLabSummaryResponse> findLabByOwner(Long ownerAccountId) {
    List<AdminAccountLabSummaryResponse> labs =
        jdbcTemplate.query(
            """
            SELECT id, lab_name, is_accepting_orders
            FROM film_labs
            WHERE owner_account_id = :ownerId
            LIMIT 1
            """,
            new MapSqlParameterSource("ownerId", ownerAccountId),
            (rs, rowNum) ->
                new AdminAccountLabSummaryResponse(
                    rs.getLong("id"),
                    rs.getString("lab_name"),
                    rs.getBoolean("is_accepting_orders")));
    return labs.stream().findFirst();
  }

  long countOpenOrders(Long accountId, Long labId) {
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("accountId", accountId)
            .addValue("statuses", OPEN_ORDER_STATUSES);
    String sql;
    if (labId != null) {
      params.addValue("labId", labId);
      sql =
          """
          SELECT COUNT(*)
          FROM service_orders
          WHERE status IN (:statuses)
            AND (photographer_account_id = :accountId OR film_lab_id = :labId)
          """;
    } else {
      sql =
          """
          SELECT COUNT(*)
          FROM service_orders
          WHERE status IN (:statuses)
            AND photographer_account_id = :accountId
          """;
    }
    Long count = jdbcTemplate.queryForObject(sql, params, Long.class);
    return count != null ? count : 0L;
  }

  long sumOutstandingCommissionDebtVnd(Long labId) {
    if (labId == null) {
      return 0L;
    }
    Long sum =
        jdbcTemplate.queryForObject(
            """
            SELECT COALESCE(SUM(total_amount_vnd - paid_amount_vnd), 0)
            FROM commission_debts
            WHERE film_lab_id = :labId AND status <> 'PAID'
            """,
            new MapSqlParameterSource("labId", labId),
            Long.class);
    return sum != null ? sum : 0L;
  }

  private static Instant toInstant(Timestamp timestamp) {
    return timestamp != null ? timestamp.toInstant() : null;
  }
}
