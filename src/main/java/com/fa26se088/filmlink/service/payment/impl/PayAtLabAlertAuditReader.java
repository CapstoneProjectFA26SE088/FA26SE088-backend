package com.fa26se088.filmlink.service.payment.impl;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UC31 / UH-22: kiểm tra chống trùng cảnh báo Admin quá hạn xác nhận PAY_AT_LAB qua {@code
 * audit_logs} (dùng index {@code ix_audit_logs_target}) và lấy danh sách Admin đang hoạt động.
 */
@Component
@RequiredArgsConstructor
class PayAtLabAlertAuditReader {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  boolean hasAdminAlerted(Long paymentId) {
    Boolean exists =
        jdbcTemplate.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM audit_logs
                WHERE target_type = 'PAYMENT'
                  AND target_id = :paymentId
                  AND action = 'PAY_AT_LAB_ADMIN_ALERTED'
            )
            """,
            new MapSqlParameterSource("paymentId", paymentId),
            Boolean.class);
    return Boolean.TRUE.equals(exists);
  }

  List<Long> findActiveAdminAccountIds() {
    return jdbcTemplate.queryForList(
        """
        SELECT id FROM user_accounts
        WHERE role = 'ADMIN' AND status = 'ACTIVE'
        ORDER BY id
        """,
        new MapSqlParameterSource(),
        Long.class);
  }
}
