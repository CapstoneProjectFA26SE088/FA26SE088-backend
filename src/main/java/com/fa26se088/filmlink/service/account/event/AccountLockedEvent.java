package com.fa26se088.filmlink.service.account.event;

import java.util.Objects;

/**
 * Admin đã khoá tài khoản. Hợp đồng chung T-00: Phát publish ở P-20 (Admin khoá tài khoản), Trí
 * lắng nghe ở domain {@code order} (B1-17) để chuyển đơn sang {@code SUSPENDED}. Chưa publish và
 * chưa có listener ở T-00. {@code account} ở tầng 0 nên báo lên bằng event, không gọi thẳng
 * service tầng trên.
 *
 * @param accountId tài khoản bị khoá, không null
 * @param actorAccountId Admin thực hiện; {@code null} nếu do hệ thống
 */
public record AccountLockedEvent(Long accountId, Long actorAccountId) {

  public AccountLockedEvent {
    Objects.requireNonNull(accountId, "accountId");
  }
}
