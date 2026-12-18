package com.fa26se088.filmlink.service.archive.impl;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC74, BR-66: ảnh mẫu của một lab, dựng từ consent đang hiệu lực.
 *
 * <p>BR-36: tài khoản Photographer phải {@code ACTIVE} và không bị khoá tạm (UC50), nên phải join
 * {@code user_accounts}, {@code account_suspensions} ngay trong câu phân trang. Theo mẫu {@code
 * ReviewableOrderReader}, ở đây chỉ <b>đọc</b> bằng SQL.
 */
@Component
@RequiredArgsConstructor
class LabSampleReader {

  private static final String FROM =
      """
      FROM scan_usage_consents c
      JOIN scan_files s ON s.id = c.scan_file_id AND s.is_current
      JOIN user_accounts a ON a.id = c.granted_by_account_id AND a.status = 'ACTIVE'
      WHERE c.film_lab_id = :labId AND c.revoked_at IS NULL
        AND NOT EXISTS (SELECT 1 FROM account_suspensions p
                        WHERE p.user_account_id = a.id
                          AND p.lifted_at IS NULL AND p.ends_at > :now)
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  Page<LabSample> find(Long filmLabId, Instant now, Pageable pageable) {
    MapSqlParameterSource params =
        new MapSqlParameterSource("labId", filmLabId)
            .addValue("now", Timestamp.from(now))
            .addValue("limit", pageable.getPageSize())
            .addValue("offset", pageable.getOffset());
    Long total = jdbcTemplate.queryForObject("SELECT count(*) " + FROM, params, Long.class);
    List<LabSample> rows =
        jdbcTemplate.query(
            "SELECT s.blob_key, s.frame_number, c.granted_at, a.full_name "
                + FROM
                + " ORDER BY c.granted_at DESC, c.id DESC LIMIT :limit OFFSET :offset",
            params,
            (rs, row) ->
                new LabSample(
                    rs.getString("blob_key"),
                    rs.getObject("frame_number", Short.class),
                    rs.getTimestamp("granted_at").toInstant(),
                    rs.getString("full_name")));
    return new PageImpl<>(rows, pageable, Objects.requireNonNull(total));
  }

  record LabSample(String blobKey, Short frameNumber, Instant grantedAt, String authorName) {}
}
