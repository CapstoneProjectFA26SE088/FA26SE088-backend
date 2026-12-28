package com.fa26se088.filmlink.service.dashboard.impl;

import com.fa26se088.filmlink.dto.dashboard.request.TrendGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialActionAlertsResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialSummaryResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialTrendPointResponse;
import com.fa26se088.filmlink.dto.dashboard.response.TopLabFinancialResponse;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.dashboard.AdminFinancialDashboardService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Triển khai tổng hợp chỉ-đọc cho Dashboard tài chính Admin (UC56). Chỉ thực thi các câu {@code
 * SELECT}, không sửa dữ liệu và không inject Repository của domain khác (R4).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminFinancialDashboardServiceImpl implements AdminFinancialDashboardService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final Clock clock;

  @Override
  public FinancialSummaryResponse getSummary(Instant from, Instant to) {
    DateRange range = resolveRange(from, to);
    MapSqlParameterSource periodParams =
        new MapSqlParameterSource()
            .addValue("from", Timestamp.from(range.from()))
            .addValue("to", Timestamp.from(range.to()));
    MapSqlParameterSource snapshotParams =
        new MapSqlParameterSource().addValue("to", Timestamp.from(range.to()));

    long closedOrderGmv =
        queryLong(
            """
            SELECT COALESCE(SUM(COALESCE(final_total_vnd, estimated_total_vnd)), 0)
            FROM service_orders
            WHERE status = 'CLOSED' AND closed_at >= :from AND closed_at <= :to
            """,
            periodParams);

    long completedSaleGmv =
        queryLong(
            """
            SELECT COALESCE(SUM(item_price_vnd), 0)
            FROM consignment_sales
            WHERE status = 'COMPLETED'
              AND COALESCE(handed_over_at, updated_at) >= :from
              AND COALESCE(handed_over_at, updated_at) <= :to
            """,
            periodParams);

    long deductedOrderCommission =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM commissions
            WHERE kind = 'ORDER' AND collection_mode = 'DEDUCTED'
              AND created_at >= :from AND created_at <= :to
            """,
            periodParams);

    long deductedSaleCommission =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM commissions
            WHERE kind = 'SALE' AND collection_mode = 'DEDUCTED'
              AND created_at >= :from AND created_at <= :to
            """,
            periodParams);

    long billedDebtCommission =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM commissions
            WHERE collection_mode = 'DEBT'
              AND created_at >= :from AND created_at <= :to
            """,
            periodParams);

    long collectedDebtCommission =
        queryLong(
            """
            SELECT COALESCE(SUM(paid_amount_vnd), 0)
            FROM commission_debts
            WHERE status = 'PAID' AND settled_at >= :from AND settled_at <= :to
            """,
            periodParams);

    long uncollectedDebtReceivable =
        queryLong(
            """
            SELECT COALESCE(SUM(total_amount_vnd - paid_amount_vnd), 0)
            FROM commission_debts
            WHERE status <> 'PAID'
            """,
            new MapSqlParameterSource())
            + queryLong(
                """
                SELECT COALESCE(SUM(amount_vnd), 0)
                FROM commissions
                WHERE collection_mode = 'DEBT' AND status IN ('OPEN', 'DEFERRED')
                """,
                new MapSqlParameterSource());

    long retainedCancellationFee =
        queryLong(
            """
            SELECT COALESCE(SUM(cancellation_fee_vnd), 0)
            FROM service_orders
            WHERE status = 'CANCELLED' AND cancellation_fee_vnd > 0
              AND cancelled_at >= :from AND cancelled_at <= :to
            """,
            periodParams);

    long cancellationFeePayout =
        queryLong(
            """
            SELECT COALESCE(SUM(pi.amount_vnd), 0)
            FROM payout_items pi
            JOIN payouts p ON p.id = pi.payout_id
            JOIN service_orders o ON o.id = pi.service_order_id
            WHERE o.status = 'CANCELLED'
              AND p.created_at >= :from AND p.created_at <= :to
            """,
            periodParams);

    long netRealizedProfit =
        deductedOrderCommission
            + deductedSaleCommission
            + collectedDebtCommission
            + Math.max(0L, retainedCancellationFee - cancellationFeePayout);

    // Cash custody & escrow reconciliation snapshot at `to`
    long gatewayCashIn =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payments
            WHERE direction = 'IN' AND method = 'VNPAY' AND status = 'SUCCEEDED'
              AND succeeded_at <= :to
            """,
            snapshotParams);

    long debtTransferCashIn =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payments
            WHERE direction = 'IN' AND purpose = 'DEBT_PAYMENT' AND status = 'SUCCEEDED'
              AND succeeded_at <= :to
            """,
            snapshotParams);

    long refundCashOut =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payments
            WHERE direction = 'OUT' AND status = 'SUCCEEDED'
              AND succeeded_at <= :to
            """,
            snapshotParams);

    long paidPayoutCashOut =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payouts
            WHERE status = 'PAID' AND paid_at <= :to
            """,
            snapshotParams);

    long escrowCashBalance =
        (gatewayCashIn + debtTransferCashIn) - (refundCashOut + paidPayoutCashOut);

    long pendingPayoutLiability =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payouts
            WHERE status IN ('PENDING', 'FAILED')
            """,
            new MapSqlParameterSource());

    long unbatchedOrderEscrow =
        queryLong(
            """
            SELECT COALESCE(SUM(GREATEST(0, c.base_amount_vnd - c.amount_vnd)), 0)
            FROM commissions c
            WHERE c.kind = 'ORDER'
              AND c.collection_mode = 'DEDUCTED'
              AND c.service_order_id IS NOT NULL
              AND NOT EXISTS (
                SELECT 1 FROM payout_items pi WHERE pi.service_order_id = c.service_order_id
              )
            """,
            new MapSqlParameterSource());

    long unbatchedSaleEscrow =
        queryLong(
            """
            SELECT COALESCE(SUM(cs.seller_payout_vnd), 0)
            FROM consignment_sales cs
            WHERE cs.status = 'COMPLETED'
              AND NOT EXISTS (
                SELECT 1 FROM payout_items pi WHERE pi.consignment_sale_id = cs.id
              )
            """,
            new MapSqlParameterSource());

    long awaitingManualRefundLiability =
        queryLong(
            """
            SELECT COALESCE(SUM(amount_vnd), 0)
            FROM payments
            WHERE direction = 'OUT' AND status = 'AWAITING_MANUAL'
            """,
            new MapSqlParameterSource());

    return new FinancialSummaryResponse(
        range.from(),
        range.to(),
        closedOrderGmv,
        completedSaleGmv,
        closedOrderGmv + completedSaleGmv,
        deductedOrderCommission,
        deductedSaleCommission,
        billedDebtCommission,
        collectedDebtCommission,
        uncollectedDebtReceivable,
        retainedCancellationFee,
        cancellationFeePayout,
        netRealizedProfit,
        gatewayCashIn,
        debtTransferCashIn,
        refundCashOut,
        paidPayoutCashOut,
        escrowCashBalance,
        pendingPayoutLiability,
        unbatchedOrderEscrow + unbatchedSaleEscrow,
        awaitingManualRefundLiability);
  }

  @Override
  public List<FinancialTrendPointResponse> getTrends(
      Instant from, Instant to, TrendGranularity granularity) {
    DateRange range = resolveRange(from, to);
    TrendGranularity unit = granularity != null ? granularity : TrendGranularity.DAY;
    String truncUnit = unit == TrendGranularity.MONTH ? "month" : "day";

    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("from", Timestamp.from(range.from()))
            .addValue("to", Timestamp.from(range.to()));

    Map<LocalDate, MutableTrendBucket> buckets = new TreeMap<>();

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', closed_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(COALESCE(final_total_vnd, estimated_total_vnd)), 0) AS total"
            + " FROM service_orders"
            + " WHERE status = 'CLOSED' AND closed_at >= :from AND closed_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.gmvVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', COALESCE(handed_over_at, updated_at) AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS"
            + " bucket, COALESCE(SUM(item_price_vnd), 0) AS total"
            + " FROM consignment_sales"
            + " WHERE status = 'COMPLETED'"
            + "   AND COALESCE(handed_over_at, updated_at) >= :from"
            + "   AND COALESCE(handed_over_at, updated_at) <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.gmvVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(amount_vnd), 0) AS total"
            + " FROM commissions"
            + " WHERE collection_mode = 'DEDUCTED' AND created_at >= :from AND created_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.realizedCommissionVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', settled_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(paid_amount_vnd), 0) AS total"
            + " FROM commission_debts"
            + " WHERE status = 'PAID' AND settled_at >= :from AND settled_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.collectedDebtVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', cancelled_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(cancellation_fee_vnd), 0) AS total"
            + " FROM service_orders"
            + " WHERE status = 'CANCELLED' AND cancellation_fee_vnd > 0"
            + "   AND cancelled_at >= :from AND cancelled_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.cancellationFeeVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(amount_vnd), 0) AS total"
            + " FROM payouts"
            + " WHERE status = 'PAID' AND paid_at >= :from AND paid_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.payoutPaidVnd += v);

    accumulateBuckets(
        buckets,
        "SELECT date_trunc('"
            + truncUnit
            + "', succeeded_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS bucket,"
            + " COALESCE(SUM(amount_vnd), 0) AS total"
            + " FROM payments"
            + " WHERE direction = 'OUT' AND status = 'SUCCEEDED'"
            + "   AND succeeded_at >= :from AND succeeded_at <= :to"
            + " GROUP BY 1",
        params,
        (b, v) -> b.refundOutVnd += v);

    List<FinancialTrendPointResponse> points = new ArrayList<>(buckets.size());
    for (Map.Entry<LocalDate, MutableTrendBucket> entry : buckets.entrySet()) {
      MutableTrendBucket b = entry.getValue();
      long netProfit = b.realizedCommissionVnd + b.collectedDebtVnd + b.cancellationFeeVnd;
      points.add(
          new FinancialTrendPointResponse(
              entry.getKey(),
              b.gmvVnd,
              b.realizedCommissionVnd,
              b.collectedDebtVnd,
              b.cancellationFeeVnd,
              b.payoutPaidVnd,
              b.refundOutVnd,
              netProfit));
    }
    return points;
  }

  @Override
  public List<TopLabFinancialResponse> getTopLabs(Instant from, Instant to, int limit) {
    DateRange range = resolveRange(from, to);
    int safeLimit = Math.max(1, Math.min(limit, 50));
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("from", Timestamp.from(range.from()))
            .addValue("to", Timestamp.from(range.to()))
            .addValue("limit", safeLimit);

    return jdbcTemplate.query(
        """
        WITH order_agg AS (
          SELECT film_lab_id,
                 COUNT(*) AS closed_order_count,
                 COALESCE(SUM(COALESCE(final_total_vnd, estimated_total_vnd)), 0) AS order_gmv_vnd
          FROM service_orders
          WHERE status = 'CLOSED' AND closed_at >= :from AND closed_at <= :to
          GROUP BY film_lab_id
        ),
        sale_agg AS (
          SELECT film_lab_id,
                 COUNT(*) AS completed_sale_count,
                 COALESCE(SUM(item_price_vnd), 0) AS sale_gmv_vnd
          FROM consignment_sales
          WHERE status = 'COMPLETED'
            AND COALESCE(handed_over_at, updated_at) >= :from
            AND COALESCE(handed_over_at, updated_at) <= :to
          GROUP BY film_lab_id
        ),
        comm_agg AS (
          SELECT film_lab_id,
                 COALESCE(SUM(amount_vnd), 0) AS commission_vnd
          FROM commissions
          WHERE created_at >= :from AND created_at <= :to
          GROUP BY film_lab_id
        ),
        payout_agg AS (
          SELECT film_lab_id,
                 COALESCE(SUM(amount_vnd), 0) AS payout_paid_vnd
          FROM payouts
          WHERE recipient_type = 'FILM_LAB' AND status = 'PAID'
            AND paid_at >= :from AND paid_at <= :to
          GROUP BY film_lab_id
        ),
        debt_agg AS (
          SELECT film_lab_id,
                 COALESCE(SUM(total_amount_vnd - paid_amount_vnd), 0) AS unpaid_debt_vnd
          FROM commission_debts
          WHERE status <> 'PAID'
          GROUP BY film_lab_id
        )
        SELECT fl.id AS film_lab_id,
               fl.lab_name AS lab_name,
               COALESCE(oa.closed_order_count, 0) AS closed_order_count,
               COALESCE(sa.completed_sale_count, 0) AS completed_sale_count,
               COALESCE(oa.order_gmv_vnd, 0) + COALESCE(sa.sale_gmv_vnd, 0) AS gmv_vnd,
               COALESCE(ca.commission_vnd, 0) AS commission_generated_vnd,
               COALESCE(pa.payout_paid_vnd, 0) AS payout_paid_vnd,
               COALESCE(da.unpaid_debt_vnd, 0) AS unpaid_debt_vnd
        FROM film_labs fl
        LEFT JOIN order_agg oa ON oa.film_lab_id = fl.id
        LEFT JOIN sale_agg sa ON sa.film_lab_id = fl.id
        LEFT JOIN comm_agg ca ON ca.film_lab_id = fl.id
        LEFT JOIN payout_agg pa ON pa.film_lab_id = fl.id
        LEFT JOIN debt_agg da ON da.film_lab_id = fl.id
        WHERE COALESCE(oa.order_gmv_vnd, 0)
              + COALESCE(sa.sale_gmv_vnd, 0)
              + COALESCE(ca.commission_vnd, 0)
              + COALESCE(pa.payout_paid_vnd, 0)
              + COALESCE(da.unpaid_debt_vnd, 0) > 0
        ORDER BY gmv_vnd DESC, commission_generated_vnd DESC, fl.id ASC
        LIMIT :limit
        """,
        params,
        (rs, rowNum) ->
            new TopLabFinancialResponse(
                rs.getLong("film_lab_id"),
                rs.getString("lab_name"),
                rs.getLong("closed_order_count"),
                rs.getLong("completed_sale_count"),
                rs.getLong("gmv_vnd"),
                rs.getLong("commission_generated_vnd"),
                rs.getLong("payout_paid_vnd"),
                rs.getLong("unpaid_debt_vnd")));
  }

  @Override
  public FinancialActionAlertsResponse getActionAlerts() {
    LocalDate todayVn = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    MapSqlParameterSource empty = new MapSqlParameterSource();
    MapSqlParameterSource todayParam = new MapSqlParameterSource("today", todayVn);

    CountAndAmount manualRefunds =
        queryCountAndAmount(
            """
            SELECT COUNT(*) AS cnt, COALESCE(SUM(amount_vnd), 0) AS amt
            FROM payments
            WHERE direction = 'OUT' AND status = 'AWAITING_MANUAL'
            """,
            empty);

    CountAndAmount pendingPayouts =
        queryCountAndAmount(
            """
            SELECT COUNT(*) AS cnt, COALESCE(SUM(amount_vnd), 0) AS amt
            FROM payouts
            WHERE status = 'PENDING'
            """,
            empty);

    long failedPayoutCount =
        queryLong("SELECT COUNT(*) FROM payouts WHERE status = 'FAILED'", empty);

    long pendingDebtReportCount =
        queryLong(
            """
            SELECT COUNT(*)
            FROM payments
            WHERE purpose = 'DEBT_PAYMENT' AND status = 'PENDING'
            """,
            empty);

    CountAndAmount overdueDebts =
        queryCountAndAmount(
            """
            SELECT COUNT(*) AS cnt, COALESCE(SUM(total_amount_vnd - paid_amount_vnd), 0) AS amt
            FROM commission_debts
            WHERE status <> 'PAID' AND due_date < :today
            """,
            todayParam);

    long sanctionedLabCount =
        queryLong("SELECT COUNT(*) FROM lab_sanctions WHERE lifted_at IS NULL", empty);

    return new FinancialActionAlertsResponse(
        manualRefunds.count(),
        manualRefunds.amountVnd(),
        pendingPayouts.count(),
        pendingPayouts.amountVnd(),
        failedPayoutCount,
        pendingDebtReportCount,
        overdueDebts.count(),
        overdueDebts.amountVnd(),
        sanctionedLabCount);
  }

  private DateRange resolveRange(Instant from, Instant to) {
    Instant now = clock.instant();
    Instant resolvedTo = to != null ? to : now;
    Instant resolvedFrom =
        from != null
            ? from
            : LocalDate.now(clock.withZone(VIETNAM_ZONE))
                .withDayOfMonth(1)
                .atStartOfDay(VIETNAM_ZONE)
                .toInstant();
    if (resolvedFrom.isAfter(resolvedTo)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Thời điểm bắt đầu (from) không được lớn hơn thời điểm kết thúc (to).");
    }
    return new DateRange(resolvedFrom, resolvedTo);
  }

  private long queryLong(String sql, MapSqlParameterSource params) {
    Long value = jdbcTemplate.queryForObject(sql, params, Long.class);
    return value != null ? value : 0L;
  }

  private CountAndAmount queryCountAndAmount(String sql, MapSqlParameterSource params) {
    return jdbcTemplate.queryForObject(
        sql, params, (rs, rowNum) -> new CountAndAmount(rs.getLong("cnt"), rs.getLong("amt")));
  }

  private void accumulateBuckets(
      Map<LocalDate, MutableTrendBucket> buckets,
      String sql,
      MapSqlParameterSource params,
      BucketAccumulator accumulator) {
    jdbcTemplate.query(
        sql,
        params,
        rs -> {
          java.sql.Date sqlDate = rs.getDate("bucket");
          if (sqlDate != null) {
            LocalDate date = sqlDate.toLocalDate();
            long value = rs.getLong("total");
            MutableTrendBucket bucket =
                buckets.computeIfAbsent(date, k -> new MutableTrendBucket());
            accumulator.apply(bucket, value);
          }
        });
  }

  @FunctionalInterface
  private interface BucketAccumulator {
    void apply(MutableTrendBucket bucket, long value);
  }

  private record DateRange(Instant from, Instant to) {}

  private record CountAndAmount(long count, long amountVnd) {}

  private static final class MutableTrendBucket {
    long gmvVnd;
    long realizedCommissionVnd;
    long collectedDebtVnd;
    long cancellationFeeVnd;
    long payoutPaidVnd;
    long refundOutVnd;
  }
}
