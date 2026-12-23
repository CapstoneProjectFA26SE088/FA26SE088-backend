package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * BR-38 (B1-04): hàm tính phí huỷ thuần {@link ServiceOrderServiceImpl#cancellationFee}. Report 5:
 * Func101.
 */
class ServiceOrderCancellationFeeTest {

  @Test
  @DisplayName("Func101-UTCID01 cancellationFee 20% of 200000 returns 40000")
  void twentyPercentOf200000() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, 20d)).isEqualTo(40_000L);
  }

  @Test
  @DisplayName("Func101-UTCID02 cancellationFee rounds half up: 20% of 199999 returns 40000")
  void roundsHalfUp() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(199_999L, 20d)).isEqualTo(40_000L);
  }

  @Test
  @DisplayName("Func101-UTCID03 cancellationFee returns 0 when nothing was paid")
  void zeroPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(0L, 20d)).isZero();
  }

  @Test
  @DisplayName("Func101-UTCID04 cancellationFee returns 0 when fee rate is 0%")
  void zeroRate() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, 0d)).isZero();
  }

  @Test
  @DisplayName("Func101-UTCID05 cancellationFee is clamped to net paid when rate is 150%")
  void clampedToNetPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(100_000L, 150d)).isEqualTo(100_000L);
  }

  @Test
  @DisplayName("Func101-UTCID06 cancellationFee 100% of 200000 returns the full 200000")
  void hundredPercentReturnsNetPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, 100d)).isEqualTo(200_000L);
  }

  @Test
  @DisplayName("Func101-UTCID07 cancellationFee rounds 0.5 VND (50% of 1) up to 1")
  void halfDongRoundsUp() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(1L, 50d)).isEqualTo(1L);
  }

  @Test
  @DisplayName("Func101-UTCID08 cancellationFee rounds 0.2 VND (20% of 1) down to 0")
  void fractionBelowHalfRoundsDown() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(1L, 20d)).isZero();
  }

  @Test
  @DisplayName("Func101-UTCID09 cancellationFee returns 0 for negative net paid -1000")
  void negativeNetPaid() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(-1_000L, 20d)).isZero();
  }

  @Test
  @DisplayName("Func101-UTCID10 cancellationFee returns 0 for negative fee rate -20%")
  void negativeRate() {
    assertThat(ServiceOrderServiceImpl.cancellationFee(200_000L, -20d)).isZero();
  }
}
