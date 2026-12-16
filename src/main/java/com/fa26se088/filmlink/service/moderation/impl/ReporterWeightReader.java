package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import com.fa26se088.filmlink.service.moderation.impl.ModeratableContentRegistry.ContentKey;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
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
 * UH-29: trọng số người báo cáo và hàng đợi sắp theo trọng số. Trọng số tính khi đọc từ số báo cáo
 * {@code DISMISSED} (theo {@code handled_at}) trong 90 ngày, không lưu vào DB.
 */
@Component
@RequiredArgsConstructor
class ReporterWeightReader {

  /** Chỉ người đã có báo cáo bị bác mới có dòng; người khác trọng số 1.0. */
  private static final String WEIGHTS =
      """
      WITH reporter_weights AS (
          SELECT reporter_account_id,
                 count(*) AS dismissed,
                 CASE WHEN count(*) >= 10 THEN 0.2 WHEN count(*) >= 3 THEN 0.5 ELSE 1.0 END
                     AS weight
          FROM content_reports
          WHERE status = 'DISMISSED' AND handled_at >= :since
          GROUP BY reporter_account_id
      )
      """;

  private static final String QUEUE_GROUPS =
      """
      FROM content_reports r
      LEFT JOIN reporter_weights w ON w.reporter_account_id = r.reporter_account_id
      WHERE r.status = 'OPEN'
        AND (CAST(:targetType AS varchar) IS NULL OR r.target_type = :targetType)
      GROUP BY r.target_type, r.target_id
      HAVING count(*) >= :minReports
         AND (CAST(:violationType AS varchar) IS NULL
              OR bool_or(r.violation_type = :violationType))
      """;

  private static final BigDecimal FULL_WEIGHT = new BigDecimal("1.0");

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /** Mỗi nội dung còn báo cáo OPEN là một dòng: điểm giảm dần, rồi báo cáo đầu tiên cũ nhất. */
  Page<QueueRow> findQueue(
      ModeratableContentType targetType,
      ViolationType violationType,
      int minReports,
      Instant since,
      Pageable pageable) {
    MapSqlParameterSource parameters =
        new MapSqlParameterSource()
            .addValue("targetType", targetType == null ? null : targetType.name())
            .addValue("violationType", violationType == null ? null : violationType.name())
            .addValue("minReports", minReports)
            .addValue("since", Timestamp.from(since))
            .addValue("limit", pageable.getPageSize())
            .addValue("offset", pageable.getOffset());
    List<QueueRow> rows =
        jdbcTemplate.query(
            WEIGHTS
                + """
                  SELECT r.target_type, r.target_id, count(*) AS open_reports,
                         sum(coalesce(w.weight, 1.0)) AS weighted_score,
                         min(r.created_at) AS first_reported_at,
                         max(r.created_at) AS last_reported_at
                  """
                + QUEUE_GROUPS
                + """
                  ORDER BY weighted_score DESC, first_reported_at, r.target_type, r.target_id
                  LIMIT :limit OFFSET :offset
                  """,
            parameters,
            (rs, row) -> toQueueRow(rs));
    Long total =
        jdbcTemplate.queryForObject(
            WEIGHTS + "SELECT count(*) FROM (SELECT 1 " + QUEUE_GROUPS + ") AS targets",
            parameters,
            Long.class);
    return new PageImpl<>(rows, pageable, total == null ? 0 : total);
  }

  /** Số báo cáo OPEN theo loại vi phạm của từng nội dung. */
  Map<ContentKey, Map<ViolationType, Long>> countViolations(Collection<ContentKey> keys) {
    Map<ContentKey, Map<ViolationType, Long>> result = new HashMap<>();
    if (!keys.isEmpty()) {
      List<Object[]> pairs =
          keys.stream()
              .map(key -> new Object[] {key.targetType().name(), key.targetId()})
              .toList();
      jdbcTemplate.query(
          """
          SELECT target_type, target_id, violation_type, count(*) AS total
          FROM content_reports
          WHERE status = 'OPEN' AND (target_type, target_id) IN (:pairs)
          GROUP BY target_type, target_id, violation_type
          """,
          new MapSqlParameterSource("pairs", pairs),
          rs -> {
            result
                .computeIfAbsent(keyOf(rs), key -> new EnumMap<>(ViolationType.class))
                .put(ViolationType.valueOf(rs.getString("violation_type")), rs.getLong("total"));
          });
    }
    return result;
  }

  /** Đủ mọi {@code accountIds}, kể cả người chưa có báo cáo nào bị bác. */
  Map<Long, ReporterWeight> findWeights(Collection<Long> accountIds, Instant since) {
    Map<Long, ReporterWeight> result = new HashMap<>();
    if (accountIds.isEmpty()) {
      return result;
    }
    accountIds.forEach(id -> result.put(id, new ReporterWeight(0, FULL_WEIGHT)));
    jdbcTemplate.query(
        WEIGHTS
            + """
              SELECT reporter_account_id, dismissed, weight FROM reporter_weights
              WHERE reporter_account_id IN (:ids)
              """,
        new MapSqlParameterSource("ids", accountIds).addValue("since", Timestamp.from(since)),
        rs -> {
          result.put(
              rs.getLong("reporter_account_id"),
              new ReporterWeight(rs.getLong("dismissed"), rs.getBigDecimal("weight")));
        });
    return result;
  }

  private static QueueRow toQueueRow(ResultSet rs) throws SQLException {
    return new QueueRow(
        keyOf(rs),
        rs.getLong("open_reports"),
        rs.getBigDecimal("weighted_score"),
        rs.getTimestamp("first_reported_at").toInstant(),
        rs.getTimestamp("last_reported_at").toInstant());
  }

  private static ContentKey keyOf(ResultSet rs) throws SQLException {
    return new ContentKey(
        ModeratableContentType.valueOf(rs.getString("target_type")), rs.getLong("target_id"));
  }

  record QueueRow(
      ContentKey key,
      long openReportCount,
      BigDecimal weightedScore,
      Instant firstReportedAt,
      Instant lastReportedAt) {}

  record ReporterWeight(long dismissed, BigDecimal weight) {}
}
