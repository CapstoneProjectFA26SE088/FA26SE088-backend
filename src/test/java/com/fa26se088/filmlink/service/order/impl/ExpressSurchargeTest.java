package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ExpressSurchargeTest {

  @ParameterizedTest(name = "{0}% của {1} = {2}")
  @DisplayName("BR-63 phụ phí Express = % giá trị dịch vụ của cuộn, làm tròn nửa lên")
  @CsvSource({
    "0, 110000, 0",
    "20, 110000, 22000",
    "20, 33333, 6667", // 6666,6
    "50, 33333, 16667", // 16666,5
    "20, 33332, 6666", // 6666,4
    "100, 33333, 33333",
    "100, 50000000, 50000000"
  })
  void surchargeIsRoundedHalfUp(int percent, long serviceValue, long expected) {
    assertThat(ServiceOrderServiceImpl.expressSurcharge(percent, serviceValue)).isEqualTo(expected);
  }
}
