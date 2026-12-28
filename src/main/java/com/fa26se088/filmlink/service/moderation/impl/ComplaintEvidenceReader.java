package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse.DamagedRollEvidence;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse.HandoverEvidence;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse.PaymentEvidence;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse.ShipmentEvidence;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintOrderEvidenceResponse.StageEvidence;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSummaryResponse;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import com.fa26se088.filmlink.exception.BusinessException;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC51 / UC52: truy vấn chỉ đọc ngữ cảnh đơn hàng, danh sách khiếu nại và bằng chứng tự động thu
 * thập từ các bảng {@code service_orders}, {@code film_handovers}, {@code processing_stage_records},
 * {@code payments}, {@code film_rolls}, {@code shipments}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ComplaintEvidenceReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final StorageClient storageClient;

  record OrderContext(
      Long orderId,
      String orderCode,
      String orderStatus,
      String paymentMethod,
      Instant closedAt,
      Long photographerAccountId,
      Long filmLabId,
      String labName,
      Long labOwnerAccountId) {}

  record SaleContext(
      Long saleId,
      Long buyerAccountId,
      Long filmLabId,
      String labName,
      Long labOwnerAccountId) {}

  Optional<OrderContext> findOrderContext(Long serviceOrderId) {
    if (serviceOrderId == null) {
      return Optional.empty();
    }
    List<OrderContext> rows =
        jdbcTemplate.query(
            """
            SELECT o.id, o.order_code, o.status, o.payment_method, o.closed_at,
                   o.photographer_account_id, o.film_lab_id, l.lab_name, l.owner_account_id
            FROM service_orders o
            JOIN film_labs l ON l.id = o.film_lab_id
            WHERE o.id = :orderId
            """,
            new MapSqlParameterSource("orderId", serviceOrderId),
            (rs, rowNum) ->
                new OrderContext(
                    rs.getLong("id"),
                    rs.getString("order_code"),
                    rs.getString("status"),
                    rs.getString("payment_method"),
                    toInstant(rs.getTimestamp("closed_at")),
                    rs.getLong("photographer_account_id"),
                    rs.getLong("film_lab_id"),
                    rs.getString("lab_name"),
                    rs.getLong("owner_account_id")));
    return rows.stream().findFirst();
  }

  Optional<SaleContext> findSaleContext(Long consignmentSaleId) {
    if (consignmentSaleId == null) {
      return Optional.empty();
    }
    List<SaleContext> rows =
        jdbcTemplate.query(
            """
            SELECT s.id, s.buyer_account_id, l.id AS film_lab_id, l.lab_name, l.owner_account_id
            FROM consignment_sales s
            JOIN consignment_listings cl ON cl.id = s.consignment_listing_id
            JOIN consignment_items ci ON ci.id = cl.consignment_item_id
            JOIN consignment_bookings cb ON cb.id = ci.consignment_booking_id
            JOIN film_labs l ON l.id = cb.film_lab_id
            WHERE s.id = :saleId
            """,
            new MapSqlParameterSource("saleId", consignmentSaleId),
            (rs, rowNum) ->
                new SaleContext(
                    rs.getLong("id"),
                    rs.getLong("buyer_account_id"),
                    rs.getLong("film_lab_id"),
                    rs.getString("lab_name"),
                    rs.getLong("owner_account_id")));
    return rows.stream().findFirst();
  }

  Page<ComplaintSummaryResponse> findMyComplaints(Long accountId, Pageable pageable) {
    MapSqlParameterSource params = new MapSqlParameterSource("accountId", accountId);
    String baseFrom =
        """
        FROM complaints c
        LEFT JOIN service_orders o ON o.id = c.service_order_id
        LEFT JOIN film_labs ol ON ol.id = o.film_lab_id
        LEFT JOIN consignment_sales cs ON cs.id = c.consignment_sale_id
        LEFT JOIN consignment_listings cl ON cl.id = cs.consignment_listing_id
        LEFT JOIN consignment_items ci ON ci.id = cl.consignment_item_id
        LEFT JOIN consignment_bookings cb ON cb.id = ci.consignment_booking_id
        LEFT JOIN film_labs sl ON sl.id = cb.film_lab_id
        WHERE c.raised_by_account_id = :accountId
           OR o.photographer_account_id = :accountId
           OR ol.owner_account_id = :accountId
           OR cs.buyer_account_id = :accountId
           OR sl.owner_account_id = :accountId
        """;
    return querySummaries(baseFrom, params, " ORDER BY c.created_at DESC, c.id DESC", pageable);
  }

  Page<ComplaintSummaryResponse> findAdminComplaints(
      ComplaintStatus status, ComplaintType complaintType, Long labId, Pageable pageable) {
    MapSqlParameterSource params = new MapSqlParameterSource();
    StringBuilder where = new StringBuilder(" WHERE 1 = 1");
    if (status != null) {
      where.append(" AND c.status = :status");
      params.addValue("status", status.name());
    }
    if (complaintType != null) {
      where.append(" AND c.complaint_type = :complaintType");
      params.addValue("complaintType", complaintType.name());
    }
    if (labId != null) {
      where.append(" AND COALESCE(ol.id, sl.id) = :labId");
      params.addValue("labId", labId);
    }

    String baseFrom =
        """
        FROM complaints c
        LEFT JOIN service_orders o ON o.id = c.service_order_id
        LEFT JOIN film_labs ol ON ol.id = o.film_lab_id
        LEFT JOIN consignment_sales cs ON cs.id = c.consignment_sale_id
        LEFT JOIN consignment_listings cl ON cl.id = cs.consignment_listing_id
        LEFT JOIN consignment_items ci ON ci.id = cl.consignment_item_id
        LEFT JOIN consignment_bookings cb ON cb.id = ci.consignment_booking_id
        LEFT JOIN film_labs sl ON sl.id = cb.film_lab_id
        """
            + where;
    return querySummaries(baseFrom, params, " ORDER BY c.created_at ASC, c.id ASC", pageable);
  }

  long calculateNetPaidForOrder(Long serviceOrderId) {
    Long net =
        jdbcTemplate.queryForObject(
            """
            SELECT COALESCE(SUM(
                CASE
                    WHEN purpose IN ('ORDER_PAYMENT', 'ORDER_TOP_UP') THEN amount_vnd
                    WHEN purpose = 'ORDER_REFUND' THEN -amount_vnd
                    ELSE 0
                END
            ), 0)
            FROM payments
            WHERE service_order_id = :orderId
              AND status = 'SUCCEEDED'
            """,
            new MapSqlParameterSource("orderId", serviceOrderId),
            Long.class);
    return net != null ? Math.max(0L, net) : 0L;
  }

  ComplaintOrderEvidenceResponse loadOrderEvidence(OrderContext order) {
    if (order == null) {
      return null;
    }
    MapSqlParameterSource params = new MapSqlParameterSource("orderId", order.orderId());

    // 1. Roll counts (declared vs received)
    Map<String, Integer> rollCounts =
        jdbcTemplate.query(
            """
            SELECT
                COUNT(*) AS declared_count,
                COUNT(*) FILTER (WHERE status IN ('RECEIVED', 'DAMAGED')) AS received_count
            FROM film_rolls
            WHERE service_order_id = :orderId
            """,
            params,
            rs -> {
              Map<String, Integer> map = new HashMap<>();
              if (rs.next()) {
                map.put("declared", rs.getInt("declared_count"));
                map.put("received", rs.getInt("received_count"));
              }
              return map;
            });
    int declaredRollCount = rollCounts != null ? rollCounts.getOrDefault("declared", 0) : 0;
    int receivedRollCount = rollCounts != null ? rollCounts.getOrDefault("received", 0) : 0;

    // 2. Handovers + signed photo URLs
    Map<Long, List<URI>> handoverPhotos = new HashMap<>();
    jdbcTemplate.query(
        """
        SELECT p.film_handover_id, p.blob_key
        FROM film_handover_photos p
        JOIN film_handovers h ON h.id = p.film_handover_id
        WHERE h.service_order_id = :orderId
        ORDER BY p.id ASC
        """,
        params,
        rs -> {
          URI signed = signQuietly(rs.getString("blob_key"));
          if (signed != null) {
            handoverPhotos
                .computeIfAbsent(rs.getLong("film_handover_id"), k -> new ArrayList<>())
                .add(signed);
          }
        });

    List<HandoverEvidence> handovers =
        jdbcTemplate.query(
            """
            SELECT id, handover_point, roll_count, note, occurred_at
            FROM film_handovers
            WHERE service_order_id = :orderId
            ORDER BY occurred_at ASC, id ASC
            """,
            params,
            (rs, rowNum) -> {
              long id = rs.getLong("id");
              return new HandoverEvidence(
                  id,
                  rs.getString("handover_point"),
                  rs.getInt("roll_count"),
                  rs.getString("note"),
                  toInstant(rs.getTimestamp("occurred_at")),
                  handoverPhotos.getOrDefault(id, List.of()));
            });

    // 3. Processing stages
    List<StageEvidence> stages =
        jdbcTemplate.query(
            """
            SELECT id, stage, note, is_admin_reversion, recorded_at
            FROM processing_stage_records
            WHERE service_order_id = :orderId
            ORDER BY recorded_at ASC, id ASC
            """,
            params,
            (rs, rowNum) ->
                new StageEvidence(
                    rs.getLong("id"),
                    rs.getString("stage"),
                    rs.getString("note"),
                    rs.getBoolean("is_admin_reversion"),
                    toInstant(rs.getTimestamp("recorded_at"))));

    // 4. Payments
    List<PaymentEvidence> payments =
        jdbcTemplate.query(
            """
            SELECT id, transaction_code, purpose, direction, method, status,
                   confirmation_status, amount_vnd, succeeded_at, created_at
            FROM payments
            WHERE service_order_id = :orderId
            ORDER BY created_at ASC, id ASC
            """,
            params,
            (rs, rowNum) ->
                new PaymentEvidence(
                    rs.getLong("id"),
                    rs.getString("transaction_code"),
                    rs.getString("purpose"),
                    rs.getString("direction"),
                    rs.getString("method"),
                    rs.getString("status"),
                    rs.getString("confirmation_status"),
                    rs.getLong("amount_vnd"),
                    toInstant(rs.getTimestamp("succeeded_at")),
                    toInstant(rs.getTimestamp("created_at"))));

    // 5. Damaged rolls + damage photos
    Map<Long, List<URI>> damagePhotos = new HashMap<>();
    jdbcTemplate.query(
        """
        SELECT p.film_roll_id, p.blob_key
        FROM film_roll_damage_photos p
        JOIN film_rolls r ON r.id = p.film_roll_id
        WHERE r.service_order_id = :orderId
        ORDER BY p.id ASC
        """,
        params,
        rs -> {
          URI signed = signQuietly(rs.getString("blob_key"));
          if (signed != null) {
            damagePhotos
                .computeIfAbsent(rs.getLong("film_roll_id"), k -> new ArrayList<>())
                .add(signed);
          }
        });

    List<DamagedRollEvidence> damagedRolls =
        jdbcTemplate.query(
            """
            SELECT id, roll_sequence, status
            FROM film_rolls
            WHERE service_order_id = :orderId AND status = 'DAMAGED'
            ORDER BY roll_sequence ASC
            """,
            params,
            (rs, rowNum) -> {
              long rollId = rs.getLong("id");
              return new DamagedRollEvidence(
                  rollId,
                  rs.getInt("roll_sequence"),
                  rs.getString("status"),
                  damagePhotos.getOrDefault(rollId, List.of()));
            });

    // 6. Shipments (null-safe khi P06 chưa có bản ghi vận đơn)
    List<ShipmentEvidence> shipments =
        jdbcTemplate.query(
            """
            SELECT id, provider, provider_order_code, status, updated_at
            FROM shipments
            WHERE service_order_id = :orderId
            ORDER BY id ASC
            """,
            params,
            (rs, rowNum) ->
                new ShipmentEvidence(
                    rs.getLong("id"),
                    rs.getString("provider"),
                    rs.getString("provider_order_code"),
                    rs.getString("status"),
                    toInstant(rs.getTimestamp("updated_at"))));

    return new ComplaintOrderEvidenceResponse(
        order.orderId(),
        order.orderCode(),
        order.orderStatus(),
        order.paymentMethod(),
        declaredRollCount,
        receivedRollCount,
        handovers,
        stages,
        payments,
        damagedRolls,
        shipments);
  }

  private Page<ComplaintSummaryResponse> querySummaries(
      String baseFrom, MapSqlParameterSource params, String orderBy, Pageable pageable) {
    Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + baseFrom, params, Long.class);
    long totalElements = total != null ? total : 0L;
    if (totalElements == 0L) {
      return new PageImpl<>(List.of(), pageable, 0L);
    }

    params.addValue("limit", pageable.getPageSize());
    params.addValue("offset", pageable.getOffset());

    List<ComplaintSummaryResponse> content =
        jdbcTemplate.query(
            """
            SELECT c.id, c.complaint_code, c.service_order_id, o.order_code,
                   c.consignment_sale_id,
                   COALESCE(ol.id, sl.id) AS film_lab_id,
                   COALESCE(ol.lab_name, sl.lab_name) AS lab_name,
                   c.raised_by_account_id, c.complaint_type, c.status,
                   c.conclusion, c.refund_amount_vnd, c.is_commission_waived,
                   c.information_due_at, c.resolved_at, c.created_at
            """
                + baseFrom
                + orderBy
                + " LIMIT :limit OFFSET :offset",
            params,
            (rs, rowNum) ->
                new ComplaintSummaryResponse(
                    rs.getLong("id"),
                    rs.getString("complaint_code"),
                    rs.getObject("service_order_id", Long.class),
                    rs.getString("order_code"),
                    rs.getObject("consignment_sale_id", Long.class),
                    rs.getObject("film_lab_id", Long.class),
                    rs.getString("lab_name"),
                    rs.getLong("raised_by_account_id"),
                    ComplaintType.valueOf(rs.getString("complaint_type")),
                    ComplaintStatus.valueOf(rs.getString("status")),
                    rs.getString("conclusion") != null
                        ? ComplaintConclusion.valueOf(rs.getString("conclusion"))
                        : null,
                    rs.getObject("refund_amount_vnd", Long.class),
                    rs.getBoolean("is_commission_waived"),
                    toInstant(rs.getTimestamp("information_due_at")),
                    toInstant(rs.getTimestamp("resolved_at")),
                    toInstant(rs.getTimestamp("created_at"))));
    return new PageImpl<>(content, pageable, totalElements);
  }

  private URI signQuietly(String blobKey) {
    if (blobKey == null || blobKey.isBlank()) {
      return null;
    }
    try {
      return storageClient.signedUrl(blobKey);
    } catch (BusinessException ex) {
      log.warn("Không thể ký URL cho bằng chứng {}", blobKey, ex);
      return null;
    }
  }

  private static Instant toInstant(Timestamp ts) {
    return ts != null ? ts.toInstant() : null;
  }
}
