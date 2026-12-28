package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.net.URI;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Đọc tên, avatar, role của tác giả và tên, chủ của lab cho cả trang nội dung trong một truy vấn.
 *
 * <p>{@code UserAccountService.getAccountBriefs} chưa có avatar / role và {@code
 * FilmLabService.getLabBriefs} chưa có chủ lab. Để không sửa domain account và lab, ở đây chỉ
 * <b>đọc</b> bằng SQL theo mẫu {@code LabPerformanceReader}, không ghi. Không đọc email, số điện
 * thoại (NFR-PRI-04).
 */
@Component
@RequiredArgsConstructor
class CommunityProfileReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;
  private final StorageClient storageClient;

  Map<Long, AuthorProfile> findAuthors(Collection<Long> accountIds) {
    Map<Long, AuthorProfile> result = new HashMap<>();
    if (!accountIds.isEmpty()) {
      jdbcTemplate.query(
          "SELECT id, full_name, avatar_blob_key, role, status = 'ACTIVE' AS active"
              + " FROM user_accounts WHERE id IN (:ids)",
          new MapSqlParameterSource("ids", accountIds),
          rs -> {
            String avatarBlobKey = rs.getString("avatar_blob_key");
            result.put(
                rs.getLong("id"),
                new AuthorProfile(
                    rs.getLong("id"),
                    rs.getString("full_name"),
                    avatarBlobKey == null ? null : storageClient.signedUrl(avatarBlobKey),
                    UserAccountRole.valueOf(rs.getString("role")),
                    rs.getBoolean("active")));
          });
    }
    return result;
  }

  /** UC11, BR-36: tài khoản còn ACTIVE; khoá tạm của Moderator (UC50) vẫn là ACTIVE. */
  boolean isActive(Long accountId) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM user_accounts WHERE id = :id AND status = 'ACTIVE')",
            new MapSqlParameterSource("id", accountId),
            Boolean.class));
  }

  Map<Long, LabProfile> findLabs(Collection<Long> filmLabIds) {
    Map<Long, LabProfile> result = new HashMap<>();
    if (!filmLabIds.isEmpty()) {
      jdbcTemplate.query(
          "SELECT id, lab_name, owner_account_id FROM film_labs WHERE id IN (:ids)",
          new MapSqlParameterSource("ids", filmLabIds),
          rs -> {
            result.put(
                rs.getLong("id"),
                new LabProfile(
                    rs.getLong("id"), rs.getString("lab_name"), rs.getLong("owner_account_id")));
          });
    }
    return result;
  }

  /**
   * {@code avatarUrl} là link ký có hạn, null khi chưa có avatar. {@code active} false khi tài
   * khoản bị Admin khoá, vô hiệu hoá hoặc đã xoá.
   */
  record AuthorProfile(
      Long id, String displayName, URI avatarUrl, UserAccountRole role, boolean active) {}

  record LabProfile(Long id, String name, Long ownerAccountId) {}
}
