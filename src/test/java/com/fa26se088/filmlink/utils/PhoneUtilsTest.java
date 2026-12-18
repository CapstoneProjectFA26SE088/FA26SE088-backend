package com.fa26se088.filmlink.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneUtilsTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "0901234567",
        "0901 234 567",
        "0901.234.567",
        "0901-234-567",
        "(0901) 234 567",
        " 0901\u00A0234\u2013567 ",
        "+84901234567",
        "+84 901 234 567",
        "(+84) 901-234-567",
        "+84 (0) 901 234 567"
      })
  @DisplayName("HD-02 các cách viết cùng một số đều chuẩn hoá thành 0901234567")
  void normalizesToSameNumber(String raw) {
    assertThat(PhoneUtils.normalizeVn(raw))
        .isEqualTo("0901234567")
        .matches(PhoneUtils.VN_PHONE_REGEX);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", " .-() ", "0901abc567", "+1 202 555 0123", "84901234567", "090123456",
        "090123456789", "0901/234/567", "0901+234567"})
  @DisplayName("HD-02 chữ cái, số nước ngoài, sai độ dài: chuẩn hoá xong vẫn không hợp lệ")
  void keepsInvalidNumbersInvalid(String raw) {
    assertThat(PhoneUtils.normalizeVn(raw)).doesNotMatch(PhoneUtils.VN_PHONE_REGEX);
  }

  @Test
  void nullStaysNull() {
    assertThat(PhoneUtils.normalizeVn(null)).isNull();
  }
}
