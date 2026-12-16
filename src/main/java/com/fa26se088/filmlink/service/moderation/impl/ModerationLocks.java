package com.fa26se088.filmlink.service.moderation.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Khoá theo tài khoản tới hết transaction (advisory lock của PostgreSQL). Dùng cho điều kiện "đếm
 * rồi ghi" không có dòng nào để {@code SELECT ... FOR UPDATE}; không khoá {@code user_accounts} vì
 * bảng đó thuộc domain account.
 */
@Component
@RequiredArgsConstructor
class ModerationLocks {

  private final JdbcTemplate jdbcTemplate;

  /** UH-29: hai báo cáo cùng lúc của một người không cùng lọt qua hạn mức ngày. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockReporter(Long accountId) {
    lock("content-report:" + accountId);
  }

  /** UH-30: xử lý cùng lúc hai nội dung của một tác giả thì quyết định sau thấy hình phạt trước. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lockAuthor(Long accountId) {
    lock("author-sanction:" + accountId);
  }

  private void lock(String key) {
    jdbcTemplate.query(
        "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", (rs, row) -> key, key);
  }
}
