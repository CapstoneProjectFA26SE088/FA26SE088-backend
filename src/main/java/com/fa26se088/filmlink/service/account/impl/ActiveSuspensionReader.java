package com.fa26se088.filmlink.service.account.impl;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC50: khoá tạm do Moderator áp, còn hiệu lực.
 *
 * <p>Bảng {@code account_suspensions} thuộc domain moderation (tầng 4), account (tầng 0) không được
 * inject service của moderation. Theo mẫu {@link ClosedOrderCountReader}, ở đây chỉ <b>đọc</b> bằng
 * SQL.
 */
@Component
@RequiredArgsConstructor
class ActiveSuspensionReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /** Nhiều khoá cùng hiệu lực thì lấy khoá hết hạn muộn nhất. */
  Optional<ActiveSuspension> find(Long accountId, Instant now) {
    return jdbcTemplate
        .query(
            """
            SELECT min(starts_at) OVER () AS suspended_since, ends_at, reason
            FROM account_suspensions
            WHERE user_account_id = :accountId AND lifted_at IS NULL AND ends_at > :now
            ORDER BY ends_at DESC, id DESC
            LIMIT 1
            """,
            Map.of("accountId", accountId, "now", Timestamp.from(now)),
            (rs, row) ->
                new ActiveSuspension(
                    rs.getTimestamp("suspended_since").toInstant(),
                    rs.getTimestamp("ends_at").toInstant(),
                    rs.getString("reason")))
        .stream()
        .findFirst();
  }

  /**
   * @param since lúc khoá đầu tiên còn hiệu lực bắt đầu
   * @param until lúc tài khoản dùng lại được
   */
  record ActiveSuspension(Instant since, Instant until, String reason) {}
}
