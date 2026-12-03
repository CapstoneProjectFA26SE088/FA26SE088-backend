package com.fa26se088.filmlink.service.account.event;

import java.util.Objects;

/**
 * Admin đã mở khoá tài khoản. Hợp đồng chung T-00: Phát publish ở P-20 (Admin mở khoá tài
 * khoản), Trí lắng nghe ở domain {@code order} (B1-17) để xử lý các đơn đã chuyển sang {@code
 * SUSPENDED} khi khoá. Chưa publish và chưa có listener ở T-00. {@code account} ở tầng 0 nên báo
 * lên bằng event, không gọi thẳng service tầng trên.
 *
 * @param accountId tài khoản được mở khoá, không null
 * @param actorAccountId Admin thực hiện; {@code null} nếu do hệ thống
 */
public record AccountUnlockedEvent(Long accountId, Long actorAccountId) {

  public AccountUnlockedEvent {
    Objects.requireNonNull(accountId, "accountId");
  }
}
