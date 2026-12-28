package com.fa26se088.filmlink.service.dashboard.impl;

import com.fa26se088.filmlink.dto.dashboard.request.RevenueGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueOrderResponse;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse.DebtPeriodSummary;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse.PaymentMethodBreakdown;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse.SeriesPoint;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse.ServiceTypeBreakdown;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse.Totals;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Bộ đọc SQL chỉ-đọc tổng hợp báo cáo doanh thu cho Film Lab (UC15, SCR-46, BR-10, BR-20). Không
 * truy vấn N+1 và không inject Repository của domain khác.
 */
@Component
@RequiredArgsConstructor
class LabRevenueReader {

  private static final DateTimeFormatter PERIOD_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

  private final NamedParameterJdbcTemplate jdbcTemplate;

  LabRevenueReportResponse readRevenueReport(
      long filmLabId,
      LocalDate from,
      LocalDate to,
      Instant fromInclusive,
      Instant toExclusive,
      RevenueGranularity granularity,
      LocalDate todayVn) {
    MapSqlParameterSource periodParams =
        new MapSqlParameterSource()
            .addValue("labId", filmLabId)
            .addValue("from", Timestamp.from(fromInclusive))
            .addValue("toExclusive", Timestamp.from(toExclusive));

    // BR-10: giá trị dịch vụ ưu tiên base_amount_vnd trên hoa hồng (đã loại cuộn hỏng),
    // fallback COALESCE(final_total_vnd, estimated_total_vnd).
    List<PaymentMethodBreakdown> byPaymentMethod =
        jdbcTemplate.query(
            """
            SELECT o.payment_method,
                   COUNT(*) AS closed_orders,
                   COALESCE(SUM(COALESCE(c.base_amount_vnd,
                                         COALESCE(o.final_total_vnd, o.estimated_total_vnd))), 0)
                     AS service_value_vnd,
                   COALESCE(SUM(COALESCE(c.amount_vnd, 0)), 0) AS commission_vnd
            FROM service_orders o
            LEFT JOIN commissions c
              ON c.service_order_id = o.id AND c.kind = 'ORDER'
            WHERE o.film_lab_id = :labId
              AND o.status = 'CLOSED'
              AND o.closed_at >= :from
              AND o.closed_at < :toExclusive
            GROUP BY o.payment_method
            ORDER BY service_value_vnd DESC, o.payment_method ASC
            """,
            periodParams,
            (rs, rowNum) ->
                new PaymentMethodBreakdown(
                    rs.getString("payment_method"),
                    rs.getLong("closed_orders"),
                    rs.getLong("service_value_vnd"),
                    rs.getLong("commission_vnd")));

    long closedOrders = 0L;
    long serviceValueVnd = 0L;
    long commissionVnd = 0L;
    for (PaymentMethodBreakdown pm : byPaymentMethod) {
      closedOrders += pm.closedOrders();
      serviceValueVnd += pm.serviceValueVnd();
      commissionVnd += pm.commissionVnd();
    }
    long netRevenueVnd = serviceValueVnd - commissionVnd;

    long cancellationFeeVnd =
        queryLong(
            """
            SELECT COALESCE(SUM(cancellation_fee_vnd), 0)
            FROM service_orders
            WHERE film_lab_id = :labId
              AND status = 'CANCELLED'
              AND cancellation_fee_vnd IS NOT NULL
              AND cancellation_fee_vnd > 0
              AND cancelled_at >= :from
              AND cancelled_at < :toExclusive
            """,
            periodParams);

    long payoutsReceivedVnd =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payouts
            WHERE recipient_type = 'FILM_LAB'
              AND film_lab_id = :labId
              AND status = 'PAID'
              AND paid_at >= :from
              AND paid_at < :toExclusive
            """,
            periodParams);

    List<DebtPeriodSummary> debtByBillingPeriod =
        jdbcTemplate.query(
            """
            SELECT billing_period,
                   due_date,
                   (total_amount_vnd - paid_amount_vnd) AS remaining_vnd,
                   status
            FROM commission_debts
            WHERE film_lab_id = :labId
              AND status <> 'PAID'
            ORDER BY billing_period ASC
            """,
            new MapSqlParameterSource("labId", filmLabId),
            (rs, rowNum) -> {
              LocalDate billingPeriod = rs.getDate("billing_period").toLocalDate();
              LocalDate dueDate = rs.getDate("due_date").toLocalDate();
              String rawStatus = rs.getString("status");
              String displayStatus = dueDate.isBefore(todayVn) ? "OVERDUE" : rawStatus;
              return new DebtPeriodSummary(
                  billingPeriod.format(PERIOD_FMT),
                  rs.getLong("remaining_vnd"),
                  dueDate,
                  displayStatus);
            });

    long outstandingDebtVnd =
        debtByBillingPeriod.stream().mapToLong(DebtPeriodSummary::amountVnd).sum();

    List<ServiceTypeBreakdown> byServiceType =
        jdbcTemplate.query(
            """
            SELECT st.id AS service_type_id,
                   st.display_name AS service_type_name,
                   COUNT(DISTINCT o.id) AS closed_orders,
                   COALESCE(SUM(r.unit_price_vnd
                                + r.scan_option_price_vnd
                                + r.push_pull_surcharge_vnd
                                + r.express_surcharge_vnd), 0) AS service_value_vnd
            FROM service_orders o
            JOIN film_rolls r ON r.service_order_id = o.id
            JOIN service_packages sp ON sp.id = r.service_package_id
            JOIN service_types st ON st.id = sp.service_type_id
            WHERE o.film_lab_id = :labId
              AND o.status = 'CLOSED'
              AND o.closed_at >= :from
              AND o.closed_at < :toExclusive
              AND r.status <> 'DAMAGED'
            GROUP BY st.id, st.display_name
            ORDER BY service_value_vnd DESC, st.id ASC
            """,
            periodParams,
            (rs, rowNum) ->
                new ServiceTypeBreakdown(
                    rs.getLong("service_type_id"),
                    rs.getString("service_type_name"),
                    rs.getLong("closed_orders"),
                    rs.getLong("service_value_vnd")));

    List<SeriesPoint> series = readSeries(from, to, granularity, periodParams);

    return new LabRevenueReportResponse(
        from,
        to,
        new Totals(
            closedOrders,
            serviceValueVnd,
            commissionVnd,
            netRevenueVnd,
            cancellationFeeVnd,
            payoutsReceivedVnd,
            outstandingDebtVnd),
        byPaymentMethod,
        byServiceType,
        series,
        debtByBillingPeriod);
  }

  Page<LabRevenueOrderResponse> readRevenueOrders(
      long filmLabId,
      Instant fromInclusive,
      Instant toExclusive,
      PaymentMethod paymentMethod,
      Long serviceTypeId,
      Pageable pageable) {
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("labId", filmLabId)
            .addValue("from", Timestamp.from(fromInclusive))
            .addValue("toExclusive", Timestamp.from(toExclusive));

    StringBuilder where =
        new StringBuilder(
            """
            WHERE o.film_lab_id = :labId
              AND o.status = 'CLOSED'
              AND o.closed_at >= :from
              AND o.closed_at < :toExclusive
            """);

    if (paymentMethod != null) {
      where.append(" AND o.payment_method = :paymentMethod");
      params.addValue("paymentMethod", paymentMethod.name());
    }
    if (serviceTypeId != null) {
      where.append(
          """
           AND EXISTS (
             SELECT 1
             FROM film_rolls r
             JOIN service_packages p ON p.id = r.service_package_id
             WHERE r.service_order_id = o.id
               AND p.service_type_id = :serviceTypeId
           )
          """);
      params.addValue("serviceTypeId", serviceTypeId);
    }

    long total =
        queryLong("SELECT COUNT(*) FROM service_orders o " + where, params);
    if (total == 0L) {
      return new PageImpl<>(List.of(), pageable, 0L);
    }

    params.addValue("limit", pageable.getPageSize());
    params.addValue("offset", pageable.getOffset());

    String dataSql =
        """
        SELECT o.id AS order_id,
               o.order_code,
               o.closed_at,
               o.payment_method,
               COALESCE(c.base_amount_vnd,
                        COALESCE(o.final_total_vnd, o.estimated_total_vnd)) AS service_value_vnd,
               COALESCE(c.amount_vnd, 0) AS commission_vnd
        FROM service_orders o
        LEFT JOIN commissions c
          ON c.service_order_id = o.id AND c.kind = 'ORDER'
        """
            + where
            + " ORDER BY o.closed_at DESC, o.id DESC LIMIT :limit OFFSET :offset";

    List<LabRevenueOrderResponse> rows =
        jdbcTemplate.query(
            dataSql,
            params,
            (rs, rowNum) -> {
              long serviceVal = rs.getLong("service_value_vnd");
              long comm = rs.getLong("commission_vnd");
              Timestamp closedAt = rs.getTimestamp("closed_at");
              return new LabRevenueOrderResponse(
                  rs.getLong("order_id"),
                  rs.getString("order_code"),
                  closedAt != null ? closedAt.toInstant() : null,
                  rs.getString("payment_method"),
                  serviceVal,
                  comm,
                  serviceVal - comm);
            });

    return new PageImpl<>(rows, pageable, total);
  }

  private List<SeriesPoint> readSeries(
      LocalDate from,
      LocalDate to,
      RevenueGranularity granularity,
      MapSqlParameterSource params) {
    String truncUnit =
        switch (granularity) {
          case DAY -> "day";
          case WEEK -> "week";
          case MONTH -> "month";
        };

    String sql =
        "SELECT date_trunc('"
            + truncUnit
            + "', o.closed_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COUNT(*) AS closed_orders,"
            + " COALESCE(SUM(COALESCE(c.base_amount_vnd,"
            + "                       COALESCE(o.final_total_vnd, o.estimated_total_vnd))), 0)"
            + "   AS service_value_vnd"
            + " FROM service_orders o"
            + " LEFT JOIN commissions c ON c.service_order_id = o.id AND c.kind = 'ORDER'"
            + " WHERE o.film_lab_id = :labId"
            + "   AND o.status = 'CLOSED'"
            + "   AND o.closed_at >= :from"
            + "   AND o.closed_at < :toExclusive"
            + " GROUP BY 1"
            + " ORDER BY 1 ASC";

    Map<LocalDate, SeriesPoint> actual = new HashMap<>();
    jdbcTemplate.query(
        sql,
        params,
        rs -> {
          java.sql.Date bucketDate = rs.getDate("bucket");
          if (bucketDate != null) {
            LocalDate start = bucketDate.toLocalDate();
            actual.put(
                start,
                new SeriesPoint(
                    start, rs.getLong("closed_orders"), rs.getLong("service_value_vnd")));
          }
        });

    List<SeriesPoint> filled = new ArrayList<>();
    LocalDate cursor = alignBucketStart(from, granularity);
    LocalDate endBucket = alignBucketStart(to, granularity);
    while (!cursor.isAfter(endBucket)) {
      filled.add(actual.getOrDefault(cursor, new SeriesPoint(cursor, 0L, 0L)));
      cursor = nextBucketStart(cursor, granularity);
    }
    return filled;
  }

  private static LocalDate alignBucketStart(LocalDate date, RevenueGranularity granularity) {
    return switch (granularity) {
      case DAY -> date;
      case WEEK -> date.with(DayOfWeek.MONDAY);
      case MONTH -> date.withDayOfMonth(1);
    };
  }

  private static LocalDate nextBucketStart(LocalDate current, RevenueGranularity granularity) {
    return switch (granularity) {
      case DAY -> current.plusDays(1);
      case WEEK -> current.plusWeeks(1);
      case MONTH -> current.plusMonths(1);
    };
  }

  private long queryLong(String sql, MapSqlParameterSource params) {
    Long value = jdbcTemplate.queryForObject(sql, params, Long.class);
    return value != null ? value : 0L;
  }
}
