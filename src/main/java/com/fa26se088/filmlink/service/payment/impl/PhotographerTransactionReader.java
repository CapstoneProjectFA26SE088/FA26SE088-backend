package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.dto.payment.request.PhotographerTransactionType;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionResponse;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionResponse.TransactionReference;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionSummaryResponse;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Bộ đọc SQL chỉ-đọc cho lịch sử giao dịch của Photographer (BE2-01, HD-04). Luôn lọc cứng theo
 * {@code accountId} của chủ đơn dịch vụ hoặc người mua ký gửi, không bao giờ nhận {@code accountId}
 * từ client.
 */
@Component
@RequiredArgsConstructor
class PhotographerTransactionReader {

  private static final String BASE_UNION_CTE =
      """
      WITH tx AS (
        SELECT 'PAY' AS source_kind,
               p.id AS source_id,
               'PAY-' || p.id AS tx_id,
               COALESCE(p.succeeded_at, p.created_at) AS occurred_at,
               p.purpose AS tx_type,
               CASE WHEN p.purpose = 'ORDER_REFUND' THEN 'IN' ELSE 'OUT' END AS tx_direction,
               p.amount_vnd AS amount_vnd,
               p.method AS tx_method,
               p.status AS tx_status,
               'SERVICE_ORDER' AS ref_kind,
               o.id AS ref_id,
               o.order_code AS ref_code
        FROM payments p
        JOIN service_orders o ON o.id = p.service_order_id
        WHERE o.photographer_account_id = :accountId
          AND p.purpose IN ('ORDER_PAYMENT', 'ORDER_TOP_UP', 'ORDER_REFUND')
        UNION ALL
        SELECT 'PAY' AS source_kind,
               p.id AS source_id,
               'PAY-' || p.id AS tx_id,
               COALESCE(p.succeeded_at, p.created_at) AS occurred_at,
               p.purpose AS tx_type,
               CASE WHEN p.purpose = 'SALE_REFUND' THEN 'IN' ELSE 'OUT' END AS tx_direction,
               p.amount_vnd AS amount_vnd,
               p.method AS tx_method,
               p.status AS tx_status,
               'CONSIGNMENT_SALE' AS ref_kind,
               cs.id AS ref_id,
               cs.sale_code AS ref_code
        FROM payments p
        JOIN consignment_sales cs ON cs.id = p.consignment_sale_id
        WHERE cs.buyer_account_id = :accountId
          AND p.purpose IN ('SALE_PAYMENT', 'SALE_REFUND')
        UNION ALL
        SELECT 'FEE' AS source_kind,
               o.id AS source_id,
               'FEE-' || o.id AS tx_id,
               o.cancelled_at AS occurred_at,
               'CANCELLATION_FEE' AS tx_type,
               'OUT' AS tx_direction,
               o.cancellation_fee_vnd AS amount_vnd,
               o.payment_method AS tx_method,
               'SUCCEEDED' AS tx_status,
               'SERVICE_ORDER' AS ref_kind,
               o.id AS ref_id,
               o.order_code AS ref_code
        FROM service_orders o
        WHERE o.photographer_account_id = :accountId
          AND o.status = 'CANCELLED'
          AND o.cancellation_fee_vnd IS NOT NULL
          AND o.cancellation_fee_vnd > 0
      )
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Page<PhotographerTransactionResponse> findTransactions(
      long accountId,
      Instant fromInclusive,
      Instant toExclusive,
      PhotographerTransactionType type,
      PaymentStatus status,
      Pageable pageable) {
    MapSqlParameterSource params = new MapSqlParameterSource("accountId", accountId);
    StringBuilder where = new StringBuilder(" WHERE 1 = 1");
    if (fromInclusive != null) {
      where.append(" AND occurred_at >= :from");
      params.addValue("from", Timestamp.from(fromInclusive));
    }
    if (toExclusive != null) {
      where.append(" AND occurred_at < :toExclusive");
      params.addValue("toExclusive", Timestamp.from(toExclusive));
    }
    if (type != null) {
      where.append(" AND tx_type = :txType");
      params.addValue("txType", type.name());
    }
    if (status != null) {
      where.append(" AND tx_status = :txStatus");
      params.addValue("txStatus", status.name());
    }

    Long total =
        jdbcTemplate.queryForObject(
            BASE_UNION_CTE + "SELECT COUNT(*) FROM tx" + where, params, Long.class);
    long totalCount = total != null ? total : 0L;
    if (totalCount == 0L) {
      return new PageImpl<>(List.of(), pageable, 0L);
    }

    params.addValue("limit", pageable.getPageSize());
    params.addValue("offset", pageable.getOffset());

    String dataSql =
        BASE_UNION_CTE
            + "SELECT tx_id, occurred_at, tx_type, tx_direction, amount_vnd, tx_method,"
            + " tx_status, ref_kind, ref_id, ref_code FROM tx"
            + where
            + " ORDER BY occurred_at DESC, source_kind ASC, source_id DESC"
            + " LIMIT :limit OFFSET :offset";

    List<PhotographerTransactionResponse> rows =
        jdbcTemplate.query(
            dataSql,
            params,
            (rs, rowNum) -> {
              PhotographerTransactionType txType =
                  PhotographerTransactionType.valueOf(rs.getString("tx_type"));
              String refKind = rs.getString("ref_kind");
              long refId = rs.getLong("ref_id");
              String refCode = rs.getString("ref_code");
              Timestamp occurred = rs.getTimestamp("occurred_at");
              return new PhotographerTransactionResponse(
                  rs.getString("tx_id"),
                  occurred != null ? occurred.toInstant() : null,
                  txType,
                  rs.getString("tx_direction"),
                  rs.getLong("amount_vnd"),
                  rs.getString("tx_method"),
                  rs.getString("tx_status"),
                  new TransactionReference(refKind, refId, refCode),
                  buildDescription(txType, refCode));
            });

    return new PageImpl<>(rows, pageable, totalCount);
  }

  PhotographerTransactionSummaryResponse summarize(
      long accountId, LocalDate from, LocalDate to, Instant fromInclusive, Instant toExclusive) {
    MapSqlParameterSource params = new MapSqlParameterSource("accountId", accountId);
    StringBuilder where = new StringBuilder(" WHERE tx_status = 'SUCCEEDED'");
    if (fromInclusive != null) {
      where.append(" AND occurred_at >= :from");
      params.addValue("from", Timestamp.from(fromInclusive));
    }
    if (toExclusive != null) {
      where.append(" AND occurred_at < :toExclusive");
      params.addValue("toExclusive", Timestamp.from(toExclusive));
    }

    String sql =
        BASE_UNION_CTE
            + """
            SELECT COALESCE(SUM(CASE WHEN tx_type IN ('ORDER_PAYMENT', 'ORDER_TOP_UP', 'SALE_PAYMENT')
                                     THEN amount_vnd ELSE 0 END), 0) AS total_paid_vnd,
                   COALESCE(SUM(CASE WHEN tx_type IN ('ORDER_REFUND', 'SALE_REFUND')
                                     THEN amount_vnd ELSE 0 END), 0) AS total_refunded_vnd,
                   COALESCE(SUM(CASE WHEN tx_type = 'CANCELLATION_FEE'
                                     THEN amount_vnd ELSE 0 END), 0) AS total_cancellation_fees_vnd
            FROM tx
            """
            + where;

    return jdbcTemplate.queryForObject(
        sql,
        params,
        (rs, rowNum) ->
            new PhotographerTransactionSummaryResponse(
                from,
                to,
                rs.getLong("total_paid_vnd"),
                rs.getLong("total_refunded_vnd"),
                rs.getLong("total_cancellation_fees_vnd")));
  }

  private static String buildDescription(PhotographerTransactionType type, String refCode) {
    return switch (type) {
      case ORDER_PAYMENT -> "Thanh toán đơn dịch vụ " + refCode;
      case ORDER_TOP_UP -> "Thanh toán bổ sung đơn dịch vụ " + refCode;
      case ORDER_REFUND -> "Hoàn tiền đơn dịch vụ " + refCode;
      case CANCELLATION_FEE -> "Phí huỷ đơn dịch vụ " + refCode;
      case SALE_PAYMENT -> "Thanh toán mua hàng ký gửi " + refCode;
      case SALE_REFUND -> "Hoàn tiền giao dịch ký gửi " + refCode;
    };
  }
}
