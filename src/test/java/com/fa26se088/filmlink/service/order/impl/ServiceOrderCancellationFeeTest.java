package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** BR-38 (B1-04): hàm tính phí huỷ thuần {@link ServiceOrderServiceImpl#cancellationFee}. */
class ServiceOrderCancellationFeeTest {

  @Test
  @DisplayName("B1-04 BR-38 phí huỷ 20% của 200.000 là 40.000")
  void twentyPercentOf200000() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, 20d)).isEqualTo(40_000L);
  }

  @Test
  @DisplayName("B1-04 BR-38 phí huỷ làm tròn HALF_UP về đồng: 20% của 199.999 là 40.000")
  void roundsHalfUp() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(199_999L, 20d)).isEqualTo(40_000L);
  }

  @Test
  @DisplayName("B1-04 BR-38 chưa trả gì thì phí huỷ 0")
  void zeroPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(0L, 20d)).isZero();
  }

  @Test
  @DisplayName("B1-04 BR-38 tỉ lệ 0% thì phí huỷ 0")
  void zeroRate() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, 0d)).isZero();
  }

  @Test
  @DisplayName("B1-04 BR-38 phí huỷ không vượt số đã trả")
  void clampedToNetPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(100_000L, 150d)).isEqualTo(100_000L);
  }
}
