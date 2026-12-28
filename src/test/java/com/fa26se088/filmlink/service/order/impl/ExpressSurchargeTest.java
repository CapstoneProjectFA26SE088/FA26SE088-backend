package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Func100 (Report 5): BR-63 phụ phí Express = % giá trị dịch vụ của cuộn, làm tròn nửa lên. Bảy
 * case đầu là 7 dòng {@code @CsvSource} cũ, tách thành từng {@code @Test} để mỗi UTCID là một
 * testcase riêng trong surefire XML; assertion giữ nguyên.
 */
class ExpressSurchargeTest {

  @Test
  @DisplayName("Func100-UTCID01 expressSurcharge 0% of 110000 returns 0")
  void zeroPercentOf110000() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(0, 110000)).isEqualTo(0);
  }

  @Test
  @DisplayName("Func100-UTCID02 expressSurcharge 20% of 110000 returns 22000")
  void twentyPercentOf110000() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(20, 110000)).isEqualTo(22000);
  }

  @Test
  @DisplayName("Func100-UTCID03 expressSurcharge rounds 6666.6 (20% of 33333) up to 6667")
  void twentyPercentOf33333RoundsUp() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(20, 33333)).isEqualTo(6667);
  }

  @Test
  @DisplayName("Func100-UTCID04 expressSurcharge rounds exact half 16666.5 up to 16667")
  void fiftyPercentOf33333RoundsHalfUp() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(50, 33333)).isEqualTo(16667);
  }

  @Test
  @DisplayName("Func100-UTCID05 expressSurcharge rounds 6666.4 (20% of 33332) down to 6666")
  void twentyPercentOf33332RoundsDown() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(20, 33332)).isEqualTo(6666);
  }

  @Test
  @DisplayName("Func100-UTCID06 expressSurcharge 100% of 33333 returns 33333")
  void hundredPercentOf33333() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(100, 33333)).isEqualTo(33333);
  }

  @Test
  @DisplayName("Func100-UTCID07 expressSurcharge 100% of 50000000 returns 50000000")
  void hundredPercentOfLargeValue() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(100, 50000000)).isEqualTo(50000000);
  }

  @Test
  @DisplayName("Func100-UTCID08 expressSurcharge 20% of service value 0 returns 0")
  void twentyPercentOfZero() {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(20, 0)).isZero();
  }
}
