package com.fa26se088.filmlink.service.masterdata.impl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Đếm tham chiếu khoá ngoại trước khi xoá cứng danh mục masterdata (BR-16, P-26).
 *
 * <p>Dùng SQL chỉ đọc vì {@code masterdata} ở tầng 0, không được inject repository hay service của
 * các domain tầng trên ({@code account}, {@code lab}, {@code machine}, {@code order}, {@code
 * community}, {@code ai}). Đếm toàn bộ bản ghi (kể cả không hoạt động/đã ẩn) vì ràng buộc FK của
 * PostgreSQL chặn lệnh DELETE vật lý.
 */
@Component
@RequiredArgsConstructor
public class MasterdataUsageReader {

  private static final String FILM_PROCESS_USAGES_SQL =
      """
      SELECT table_name, cnt
      FROM (
          SELECT 'film_rolls' AS table_name, COUNT(*) AS cnt
          FROM film_rolls WHERE film_process_id = :id
          UNION ALL
          SELECT 'film_stocks' AS table_name, COUNT(*) AS cnt
          FROM film_stocks WHERE default_film_process_id = :id
          UNION ALL
          SELECT 'lab_registration_application_film_processes' AS table_name, COUNT(*) AS cnt
          FROM lab_registration_application_film_processes WHERE film_process_id = :id
          UNION ALL
          SELECT 'machine_film_processes' AS table_name, COUNT(*) AS cnt
          FROM machine_film_processes WHERE film_process_id = :id
          UNION ALL
          SELECT 'order_capacity_allocations' AS table_name, COUNT(*) AS cnt
          FROM order_capacity_allocations WHERE film_process_id = :id
          UNION ALL
          SELECT 'service_packages' AS table_name, COUNT(*) AS cnt
          FROM service_packages WHERE film_process_id = :id
      ) u
      WHERE cnt > 0
      ORDER BY table_name ASC
      """;

  private static final String FILM_FORMAT_USAGES_SQL =
      """
      SELECT table_name, cnt
      FROM (
          SELECT 'film_rolls' AS table_name, COUNT(*) AS cnt
          FROM film_rolls WHERE film_format_id = :id
          UNION ALL
          SELECT 'lab_registration_application_film_formats' AS table_name, COUNT(*) AS cnt
          FROM lab_registration_application_film_formats WHERE film_format_id = :id
          UNION ALL
          SELECT 'machine_film_formats' AS table_name, COUNT(*) AS cnt
          FROM machine_film_formats WHERE film_format_id = :id
          UNION ALL
          SELECT 'order_capacity_allocations' AS table_name, COUNT(*) AS cnt
          FROM order_capacity_allocations WHERE film_format_id = :id
          UNION ALL
          SELECT 'service_packages' AS table_name, COUNT(*) AS cnt
          FROM service_packages WHERE film_format_id = :id
      ) u
      WHERE cnt > 0
      ORDER BY table_name ASC
      """;

  private static final String SERVICE_TYPE_USAGES_SQL =
      """
      SELECT table_name, cnt
      FROM (
          SELECT 'lab_registration_application_service_types' AS table_name, COUNT(*) AS cnt
          FROM lab_registration_application_service_types WHERE service_type_id = :id
          UNION ALL
          SELECT 'service_packages' AS table_name, COUNT(*) AS cnt
          FROM service_packages WHERE service_type_id = :id
      ) u
      WHERE cnt > 0
      ORDER BY table_name ASC
      """;

  private static final String FILM_STOCK_USAGES_SQL =
      """
      SELECT table_name, cnt
      FROM (
          SELECT 'film_rolls' AS table_name, COUNT(*) AS cnt
          FROM film_rolls WHERE film_stock_id = :id
          UNION ALL
          SELECT 'film_simulations' AS table_name, COUNT(*) AS cnt
          FROM film_simulations WHERE film_stock_id = :id
          UNION ALL
          SELECT 'film_stock_profiles' AS table_name, COUNT(*) AS cnt
          FROM film_stock_profiles WHERE film_stock_id = :id
          UNION ALL
          SELECT 'image_analyses' AS table_name, COUNT(*) AS cnt
          FROM image_analyses
          WHERE predicted_film_stock_id = :id OR corrected_film_stock_id = :id
          UNION ALL
          SELECT 'photo_feed_posts' AS table_name, COUNT(*) AS cnt
          FROM photo_feed_posts WHERE film_stock_id = :id
      ) u
      WHERE cnt > 0
      ORDER BY table_name ASC
      """;

  private final NamedParameterJdbcTemplate jdbc;

  public List<Map<String, Object>> findFilmProcessUsages(long id) {
    return queryUsages(FILM_PROCESS_USAGES_SQL, id);
  }

  public List<Map<String, Object>> findFilmFormatUsages(long id) {
    return queryUsages(FILM_FORMAT_USAGES_SQL, id);
  }

  public List<Map<String, Object>> findServiceTypeUsages(long id) {
    return queryUsages(SERVICE_TYPE_USAGES_SQL, id);
  }

  public List<Map<String, Object>> findFilmStockUsages(long id) {
    return queryUsages(FILM_STOCK_USAGES_SQL, id);
  }

  private List<Map<String, Object>> queryUsages(String sql, long id) {
    return jdbc.query(
        sql,
        new MapSqlParameterSource("id", id),
        (rs, rowNum) -> {
          Map<String, Object> entry = new LinkedHashMap<>();
          entry.put("table", rs.getString("table_name"));
          entry.put("count", rs.getLong("cnt"));
          return entry;
        });
  }
}
