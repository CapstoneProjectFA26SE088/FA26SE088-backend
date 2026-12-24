package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.community.response.PublicProfileResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Đọc hồ sơ công khai (LI-01) bằng SQL chỉ đọc theo mẫu {@link CommunityProfileReader}, để không sửa
 * domain account. Không đọc email, số điện thoại (NFR-PRI-04).
 */
@Component
@RequiredArgsConstructor
class PublicProfileReader {

  /** Tài khoản có trang cá nhân công khai: ACTIVE và không có khoá tạm còn hiệu lực (UC50). */
  private static final String PUBLIC_ACCOUNT =
      " u.id = :id AND u.status = 'ACTIVE'"
          + " AND u.role IN ('PHOTOGRAPHER', 'PHOTOGRAPHY_EXPERT', 'FILM_LAB_OWNER')"
          + " AND NOT EXISTS (SELECT 1 FROM account_suspensions s"
          + " WHERE s.user_account_id = u.id AND s.lifted_at IS NULL AND s.ends_at > :now)";

  private static final String PROFILE =
      """
      SELECT u.id, u.full_name, u.avatar_blob_key, u.cover_blob_key, u.role, u.created_at,
             l.id AS lab_id, l.lab_name,
             (SELECT count(*) FROM photo_feed_posts p
               WHERE p.author_account_id = u.id AND p.status = 'VISIBLE') AS feed_posts,
             (SELECT count(*) FROM forum_threads t
               WHERE t.author_account_id = u.id AND t.status = 'VISIBLE') AS forum_threads,
             s.forum_answers, s.accepted_answers
      FROM user_accounts u
      LEFT JOIN film_labs l ON l.owner_account_id = u.id
      CROSS JOIN LATERAL (
          SELECT count(*) AS forum_answers,
                 count(*) FILTER (WHERE t.accepted_answer_id = a.id) AS accepted_answers
          FROM forum_answers a JOIN forum_threads t ON t.id = a.forum_thread_id
          WHERE a.author_account_id = u.id AND a.status = 'VISIBLE' AND t.status = 'VISIBLE') s
      WHERE"""
          + PUBLIC_ACCOUNT;

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final StorageClient storageClient;
  private final Clock clock;

  Optional<PublicProfileResponse> find(Long accountId) {
    return jdbcTemplate
        .query(
            PROFILE,
            params(accountId),
            (rs, rowNum) -> {
              String avatarBlobKey = rs.getString("avatar_blob_key");
              String coverBlobKey = rs.getString("cover_blob_key");
              UserAccountRole role = UserAccountRole.valueOf(rs.getString("role"));
              return new PublicProfileResponse(
                  rs.getLong("id"),
                  rs.getString("full_name"),
                  avatarBlobKey == null ? null : storageClient.signedUrl(avatarBlobKey),
                  role,
                  role == UserAccountRole.PHOTOGRAPHY_EXPERT,
                  rs.getTimestamp("created_at").toInstant(),
                  rs.getObject("lab_id", Long.class),
                  rs.getString("lab_name"),
                  new PublicProfileResponse.Stats(
                      rs.getLong("feed_posts"),
                      rs.getLong("forum_threads"),
                      rs.getLong("forum_answers"),
                      rs.getLong("accepted_answers")),
                  coverBlobKey == null ? null : storageClient.signedUrl(coverBlobKey));
            })
        .stream()
        .findFirst();
  }

  boolean exists(Long accountId) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM user_accounts u WHERE" + PUBLIC_ACCOUNT + ")",
            params(accountId),
            Boolean.class));
  }

  private MapSqlParameterSource params(Long accountId) {
    return new MapSqlParameterSource("id", accountId)
        .addValue("now", Timestamp.from(clock.instant()));
  }
}
