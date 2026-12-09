package com.fa26se088.filmlink.service.lab.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Điểm Lab Review và tỉ lệ trả đúng hạn của lab cho trang so sánh (UC17) và gợi ý lab (UC18).
 *
 * <p>Bảng {@code lab_reviews} (community) và {@code service_orders} (order) thuộc domain tầng 3, cao
 * hơn {@code lab} (tầng 1), và hai domain đó chưa có service trả các số liệu này. Vì vậy, theo mẫu
 * {@link SqlMachineReadiness}, ở đây chỉ <b>đọc</b> bằng SQL, không ghi, không gọi service tầng
 * trên.
 */
@Component
@RequiredArgsConstructor
class LabPerformanceReader {

  /** BR-43: cửa sổ tính tỉ lệ đúng hạn. */
  static final Duration ON_TIME_WINDOW = Duration.ofDays(90);

  /** BR-43: dưới số đơn đã tới hạn này thì chưa đủ dữ liệu ({@code onTimeRate = null}). */
  static final int ON_TIME_MIN_ORDERS = 3;

  /** UC37 / UC50: review HIDDEN hoặc REMOVED không tính vào điểm trung bình. */
  private static final String RATINGS =
      """
      SELECT film_lab_id, avg(rating) AS avg_rating, count(*) AS review_count
      FROM lab_reviews
      WHERE film_lab_id IN (:ids) AND status = 'VISIBLE'
      GROUP BY film_lab_id
      """;

  /**
   * BR-43: đơn đã tới hạn trong 90 ngày = có {@code promised_return_at} trong cửa sổ, không bị huỷ,
   * và hoặc đã qua ngày hẹn, hoặc đã bàn giao. Đúng hạn = {@code delivered_at <=
   * promised_return_at}. Bảng đơn không có cột thời điểm "sẵn sàng bàn giao", nên mốc "xong" là
   * {@code delivered_at}.
   */
  private static final String ON_TIME =
      """
      SELECT film_lab_id,
             count(*) AS due_count,
             count(*) FILTER (WHERE delivered_at IS NOT NULL
                                AND delivered_at <= promised_return_at) AS on_time_count
      FROM service_orders
      WHERE film_lab_id IN (:ids)
        AND status <> 'CANCELLED'
        AND promised_return_at IS NOT NULL
        AND promised_return_at >= :since
        AND (promised_return_at <= :now OR delivered_at IS NOT NULL)
      GROUP BY film_lab_id
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final Clock clock;

  /**
   * Số liệu của từng lab trong {@code labIds}. Lab không có review / đơn vẫn có mặt trong kết quả
   * với {@code averageRating = null}, {@code reviewCount = 0}, {@code onTimeRate = null}.
   */
  Map<Long, LabPerformance> read(Collection<Long> labIds) {
    Map<Long, LabPerformance> result = new HashMap<>();
    if (labIds.isEmpty()) {
      return result;
    }
    labIds.forEach(id -> result.put(id, LabPerformance.EMPTY));

    jdbcTemplate.query(
        RATINGS,
        new MapSqlParameterSource("ids", labIds),
        rs -> {
          long labId = rs.getLong("film_lab_id");
          BigDecimal average = rs.getBigDecimal("avg_rating");
          result.put(
              labId,
              new LabPerformance(
                  average == null ? null : average.setScale(2, RoundingMode.HALF_UP).doubleValue(),
                  rs.getLong("review_count"),
                  null));
        });

    Instant now = clock.instant();
    MapSqlParameterSource onTimeParams =
        new MapSqlParameterSource("ids", labIds)
            .addValue("now", Timestamp.from(now))
            .addValue("since", Timestamp.from(now.minus(ON_TIME_WINDOW)));
    jdbcTemplate.query(
        ON_TIME,
        onTimeParams,
        rs -> {
          long labId = rs.getLong("film_lab_id");
          long due = rs.getLong("due_count");
          long onTime = rs.getLong("on_time_count");
          LabPerformance current = result.get(labId);
          result.put(
              labId,
              new LabPerformance(
                  current.averageRating(), current.reviewCount(), onTimeRate(due, onTime)));
        });
    return result;
  }

  /** BR-43: tỉ lệ 0..1 làm tròn 2 chữ số; dưới {@value #ON_TIME_MIN_ORDERS} đơn → {@code null}. */
  static Double onTimeRate(long dueCount, long onTimeCount) {
    if (dueCount < ON_TIME_MIN_ORDERS) {
      return null;
    }
    return BigDecimal.valueOf(onTimeCount)
        .divide(BigDecimal.valueOf(dueCount), 2, RoundingMode.HALF_UP)
        .doubleValue();
  }

  /**
   * Số liệu một lab.
   *
   * @param averageRating trung bình 1–5 (2 chữ số); {@code null} khi chưa có review
   * @param reviewCount số review đang hiển thị
   * @param onTimeRate 0..1; {@code null} khi chưa đủ dữ liệu
   */
  record LabPerformance(Double averageRating, long reviewCount, Double onTimeRate) {
    static final LabPerformance EMPTY = new LabPerformance(null, 0, null);
  }
}
