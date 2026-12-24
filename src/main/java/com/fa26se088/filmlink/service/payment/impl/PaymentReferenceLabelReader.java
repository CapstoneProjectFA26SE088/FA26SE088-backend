package com.fa26se088.filmlink.service.payment.impl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Bộ đọc chỉ-đọc (SELECT) nhãn hiển thị liên domain (tên Lab, email/họ tên tài khoản, mã đơn hàng,
 * mã giao dịch ký gửi, tên gói dịch vụ) dành cho các màn hình quản trị dòng tiền của Admin.
 *
 * <p>Tuân thủ R4 (theo mẫu {@code LabSignalReader}): không inject Repository của domain khác vào
 * {@code service/payment/impl}.
 */
@Component
@RequiredArgsConstructor
class PaymentReferenceLabelReader {

  private static final String LAB_NAMES_SQL =
      "SELECT id, lab_name FROM film_labs WHERE id IN (:ids)";

  private static final String LAB_EXISTS_SQL =
      "SELECT count(*) FROM film_labs WHERE id = :id";

  private static final String ACCOUNT_LABELS_SQL =
      "SELECT id, email, full_name FROM user_accounts WHERE id IN (:ids)";

  private static final String ORDER_REFS_SQL =
      """
      SELECT id, order_code, status, estimated_total_vnd, final_total_vnd, cancellation_fee_vnd
      FROM service_orders
      WHERE id IN (:ids)
      """;

  /**
   * BE2-03 (KG-23, HD-04): đơn {@code ONLINE} bị huỷ có phí huỷ dương, chưa vào {@code
   * payout_items} và không có khiếu nại đang mở.
   */
  private static final String PAYABLE_CANCELLATION_FEE_ORDERS_SQL =
      """
      SELECT o.id AS service_order_id,
             o.film_lab_id,
             o.cancellation_fee_vnd
      FROM service_orders o
      WHERE o.payment_method = 'ONLINE'
        AND o.status = 'CANCELLED'
        AND o.cancellation_fee_vnd IS NOT NULL
        AND o.cancellation_fee_vnd > 0
        AND NOT EXISTS (
          SELECT 1 FROM payout_items pi WHERE pi.service_order_id = o.id
        )
        AND NOT EXISTS (
          SELECT 1 FROM complaints c
          WHERE c.service_order_id = o.id AND c.status <> 'RESOLVED'
        )
      ORDER BY o.film_lab_id, o.id
      """;

  private static final String ORDER_PACKAGE_IDS_SQL =
      """
      SELECT DISTINCT service_order_id, service_package_id
      FROM film_rolls
      WHERE service_order_id IN (:ids)
      """;

  private static final String SALE_REFS_SQL =
      """
      SELECT id, sale_code, item_price_vnd, consignment_fee_vnd, commission_vnd, seller_payout_vnd
      FROM consignment_sales
      WHERE id IN (:ids)
      """;

  private static final String PACKAGE_LABELS_SQL =
      """
      SELECT sp.id, sp.film_lab_id, sp.package_name, fl.lab_name AS lab_name
      FROM service_packages sp
      JOIN film_labs fl ON fl.id = sp.film_lab_id
      WHERE sp.id IN (:ids)
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Map<Long, String> findLabNames(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, String> result = new HashMap<>();
    jdbcTemplate.query(
        LAB_NAMES_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          result.put(rs.getLong("id"), rs.getString("lab_name"));
        });
    return result;
  }

  boolean labExists(Long labId) {
    if (labId == null) {
      return false;
    }
    Long count =
        jdbcTemplate.queryForObject(
            LAB_EXISTS_SQL, new MapSqlParameterSource("id", labId), Long.class);
    return count != null && count > 0;
  }

  Map<Long, AccountLabel> findAccountLabels(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, AccountLabel> result = new HashMap<>();
    jdbcTemplate.query(
        ACCOUNT_LABELS_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          long id = rs.getLong("id");
          result.put(id, new AccountLabel(id, rs.getString("email"), rs.getString("full_name")));
        });
    return result;
  }

  Map<Long, OrderRef> findOrderRefs(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, OrderRef> result = new HashMap<>();
    jdbcTemplate.query(
        ORDER_REFS_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          long id = rs.getLong("id");
          Long finalTotal = (Long) rs.getObject("final_total_vnd");
          long estimated = rs.getLong("estimated_total_vnd");
          Long cancellationFee = (Long) rs.getObject("cancellation_fee_vnd");
          result.put(
              id,
              new OrderRef(
                  id,
                  rs.getString("order_code"),
                  rs.getString("status"),
                  finalTotal != null ? finalTotal : estimated,
                  cancellationFee));
        });
    return result;
  }

  List<EligibleCancellationFeeOrder> findPayableCancellationFeeOrders() {
    return jdbcTemplate.query(
        PAYABLE_CANCELLATION_FEE_ORDERS_SQL,
        new MapSqlParameterSource(),
        (rs, rowNum) ->
            new EligibleCancellationFeeOrder(
                rs.getLong("service_order_id"),
                rs.getLong("film_lab_id"),
                rs.getLong("cancellation_fee_vnd")));
  }

  Map<Long, List<Long>> findOrderPackageIds(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, List<Long>> result = new HashMap<>();
    jdbcTemplate.query(
        ORDER_PACKAGE_IDS_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          long orderId = rs.getLong("service_order_id");
          long packageId = rs.getLong("service_package_id");
          result.computeIfAbsent(orderId, k -> new ArrayList<>()).add(packageId);
        });
    return result;
  }

  Map<Long, SaleRef> findSaleRefs(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, SaleRef> result = new HashMap<>();
    jdbcTemplate.query(
        SALE_REFS_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          long id = rs.getLong("id");
          result.put(
              id,
              new SaleRef(
                  id,
                  rs.getString("sale_code"),
                  rs.getLong("item_price_vnd"),
                  rs.getLong("consignment_fee_vnd"),
                  rs.getLong("commission_vnd"),
                  rs.getLong("seller_payout_vnd")));
        });
    return result;
  }

  Map<Long, PackageLabel> findPackageLabels(Collection<Long> rawIds) {
    Set<Long> ids = cleanIds(rawIds);
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<Long, PackageLabel> result = new HashMap<>();
    jdbcTemplate.query(
        PACKAGE_LABELS_SQL,
        new MapSqlParameterSource("ids", ids),
        rs -> {
          long id = rs.getLong("id");
          result.put(
              id,
              new PackageLabel(
                  id,
                  rs.getLong("film_lab_id"),
                  rs.getString("lab_name"),
                  rs.getString("package_name")));
        });
    return result;
  }

  Optional<PackageLabel> findPackageLabel(Long packageId) {
    if (packageId == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(findPackageLabels(Set.of(packageId)).get(packageId));
  }

  private static Set<Long> cleanIds(Collection<Long> rawIds) {
    if (rawIds == null || rawIds.isEmpty()) {
      return Set.of();
    }
    return rawIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
  }

  record AccountLabel(long id, String email, String fullName) {
    String displayName() {
      if (fullName != null && !fullName.isBlank()) {
        return email != null && !email.isBlank() ? fullName + " (" + email + ")" : fullName;
      }
      return email;
    }
  }

  record OrderRef(
      long id,
      String orderCode,
      String status,
      long effectiveTotalVnd,
      Long cancellationFeeVnd) {}

  record EligibleCancellationFeeOrder(
      long serviceOrderId, long filmLabId, long cancellationFeeVnd) {}

  record SaleRef(
      long id,
      String saleCode,
      long itemPriceVnd,
      long consignmentFeeVnd,
      long commissionVnd,
      long sellerPayoutVnd) {}

  record PackageLabel(long id, long filmLabId, String labName, String packageName) {}
}
