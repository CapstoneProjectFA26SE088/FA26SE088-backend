package com.fa26se088.filmlink.service.ai.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Tín hiệu chỉ-đọc cho gợi ý lab (UC18) mà các domain sở hữu chưa có service public trả đúng thông
 * tin: nợ hoa hồng quá hạn / chế tài (payment, BR-11, BR-21) và lịch sử đơn của user (order).
 *
 * <p>Theo mẫu {@code SqlMachineReadiness}: chỉ {@code SELECT}, không ghi, không khoá. Domain ai ở
 * tầng 4 nên được phép đọc dữ liệu tầng dưới; dùng SQL thay vì inject repository của domain khác
 * (R4). {@code CommissionDebtService} hiện chỉ có thao tác theo một lab / một kỳ, không có câu hỏi
 * "lab nào đang quá hạn".
 */
@Component
@RequiredArgsConstructor
class LabSignalReader {

  /** Ngày đến hạn của kỳ nợ tính theo giờ Việt Nam. */
  static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  /**
   * BR-11 / BR-21 mức 1: kỳ nợ chưa trả đủ ({@code UNPAID}, {@code PARTIALLY_PAID}) đã qua {@code
   * due_date} (từ 1 ngày quá hạn), hoặc lab còn chế tài chưa gỡ ({@code lifted_at IS NULL}, mức ≥
   * 1).
   */
  private static final String EXCLUDED_LABS =
      """
      SELECT d.film_lab_id
      FROM commission_debts d
      WHERE d.film_lab_id IN (:ids)
        AND d.status <> 'PAID'
        AND d.due_date < :today
      UNION
      SELECT s.film_lab_id
      FROM lab_sanctions s
      WHERE s.film_lab_id IN (:ids)
        AND s.lifted_at IS NULL
        AND s.sanction_level >= 1
      """;

  private static final String ORDER_COUNT =
      """
      SELECT count(*) FROM service_orders
      WHERE photographer_account_id = :accountId AND status <> 'CANCELLED'
      """;

  /** Khổ user đặt nhiều cuộn nhất (đơn không bị huỷ); hoà thì id nhỏ trước. */
  private static final String TOP_FORMAT =
      """
      SELECT r.film_format_id
      FROM film_rolls r
      JOIN service_orders o ON o.id = r.service_order_id
      WHERE o.photographer_account_id = :accountId AND o.status <> 'CANCELLED'
      GROUP BY r.film_format_id
      ORDER BY count(*) DESC, r.film_format_id
      LIMIT 1
      """;

  /** Quy trình user đặt nhiều cuộn nhất (đơn không bị huỷ); hoà thì id nhỏ trước. */
  private static final String TOP_PROCESS =
      """
      SELECT r.film_process_id
      FROM film_rolls r
      JOIN service_orders o ON o.id = r.service_order_id
      WHERE o.photographer_account_id = :accountId AND o.status <> 'CANCELLED'
      GROUP BY r.film_process_id
      ORDER BY count(*) DESC, r.film_process_id
      LIMIT 1
      """;

  /** Lab user từng đặt thành công: có đơn đã {@code CLOSED}. */
  private static final String CLOSED_LABS =
      """
      SELECT DISTINCT film_lab_id FROM service_orders
      WHERE photographer_account_id = :accountId AND status = 'CLOSED'
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final Clock clock;

  /** BR-11: id các lab trong {@code labIds} phải loại khỏi gợi ý vì nợ quá hạn / chế tài. */
  Set<Long> findExcludedLabIds(Collection<Long> labIds) {
    if (labIds.isEmpty()) {
      return Set.of();
    }
    LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
    List<Long> ids =
        jdbcTemplate.queryForList(
            EXCLUDED_LABS,
            new MapSqlParameterSource("ids", labIds).addValue("today", today),
            Long.class);
    return new HashSet<>(ids);
  }

  /** UC18: lịch sử đơn của user (khổ / quy trình dùng nhiều nhất, lab từng đặt thành công). */
  UserOrderHistory readHistory(Long accountId) {
    MapSqlParameterSource params = new MapSqlParameterSource("accountId", accountId);
    Long orders = jdbcTemplate.queryForObject(ORDER_COUNT, params, Long.class);
    if (orders == null || orders == 0) {
      return UserOrderHistory.EMPTY;
    }
    return new UserOrderHistory(
        true,
        Set.copyOf(jdbcTemplate.queryForList(TOP_FORMAT, params, Long.class)),
        Set.copyOf(jdbcTemplate.queryForList(TOP_PROCESS, params, Long.class)),
        Set.copyOf(jdbcTemplate.queryForList(CLOSED_LABS, params, Long.class)));
  }

  /**
   * Lịch sử đơn của một user.
   *
   * @param hasOrders có ít nhất một đơn không bị huỷ; {@code false} = cold start
   * @param topFilmFormatIds khổ dùng nhiều nhất (0 hoặc 1 phần tử)
   * @param topFilmProcessIds quy trình dùng nhiều nhất (0 hoặc 1 phần tử)
   * @param closedLabIds lab user có đơn {@code CLOSED}
   */
  record UserOrderHistory(
      boolean hasOrders,
      Set<Long> topFilmFormatIds,
      Set<Long> topFilmProcessIds,
      Set<Long> closedLabIds) {
    static final UserOrderHistory EMPTY = new UserOrderHistory(false, Set.of(), Set.of(), Set.of());
  }
}
