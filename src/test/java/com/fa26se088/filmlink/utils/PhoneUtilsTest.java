package com.fa26se088.filmlink.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * HD-02: chuẩn hoá số điện thoại Việt Nam. Report 5: Func104. Các case UTCID01–UTCID19 là 19 giá
 * trị của hai {@code @ParameterizedTest} cũ, tách thành từng {@code @Test} để mỗi UTCID là một
 * testcase riêng trong surefire XML; assertion giữ nguyên.
 */
class PhoneUtilsTest {

  private static void assertNormalizedToSameNumber(String raw) {
    assertThat(PhoneUtils.normalizeVn(raw))
        .isEqualTo("0901234567")
        .matches(PhoneUtils.VN_PHONE_REGEX);
  }

  private static void assertStaysInvalid(String raw) {
    assertThat(PhoneUtils.normalizeVn(raw)).doesNotMatch(PhoneUtils.VN_PHONE_REGEX);
  }

  @Test
  @DisplayName("Func104-UTCID01 normalizeVn keeps plain 0901234567 unchanged")
  void plainNumber() {
    assertNormalizedToSameNumber("0901234567");
  }

  @Test
  @DisplayName("Func104-UTCID02 normalizeVn removes spaces in 0901 234 567")
  void spaces() {
    assertNormalizedToSameNumber("0901 234 567");
  }

  @Test
  @DisplayName("Func104-UTCID03 normalizeVn removes dots in 0901.234.567")
  void dots() {
    assertNormalizedToSameNumber("0901.234.567");
  }

  @Test
  @DisplayName("Func104-UTCID04 normalizeVn removes hyphens in 0901-234-567")
  void hyphens() {
    assertNormalizedToSameNumber("0901-234-567");
  }

  @Test
  @DisplayName("Func104-UTCID05 normalizeVn removes parentheses in (0901) 234 567")
  void parentheses() {
    assertNormalizedToSameNumber("(0901) 234 567");
  }

  @Test
  @DisplayName("Func104-UTCID06 normalizeVn removes no-break space and en dash")
  void unicodeSeparators() {
    assertNormalizedToSameNumber(" 0901\u00A0234\u2013567 ");
  }

  @Test
  @DisplayName("Func104-UTCID07 normalizeVn converts +84901234567 to 0901234567")
  void plus84Prefix() {
    assertNormalizedToSameNumber("+84901234567");
  }

  @Test
  @DisplayName("Func104-UTCID08 normalizeVn converts +84 901 234 567 to 0901234567")
  void plus84WithSpaces() {
    assertNormalizedToSameNumber("+84 901 234 567");
  }

  @Test
  @DisplayName("Func104-UTCID09 normalizeVn converts (+84) 901-234-567 to 0901234567")
  void plus84InParentheses() {
    assertNormalizedToSameNumber("(+84) 901-234-567");
  }

  @Test
  @DisplayName("Func104-UTCID10 normalizeVn converts +84 (0) 901 234 567 to 0901234567")
  void plus84WithTrunkZero() {
    assertNormalizedToSameNumber("+84 (0) 901 234 567");
  }

  @Test
  @DisplayName("Func104-UTCID11 normalizeVn of empty string stays invalid")
  void emptyString() {
    assertStaysInvalid("");
  }

  @Test
  @DisplayName("Func104-UTCID12 normalizeVn of separators only stays invalid")
  void separatorsOnly() {
    assertStaysInvalid(" .-() ");
  }

  @Test
  @DisplayName("Func104-UTCID13 normalizeVn keeps letters so 0901abc567 stays invalid")
  void letters() {
    assertStaysInvalid("0901abc567");
  }

  @Test
  @DisplayName("Func104-UTCID14 normalizeVn of foreign number +1 202 555 0123 stays invalid")
  void foreignNumber() {
    assertStaysInvalid("+1 202 555 0123");
  }

  @Test
  @DisplayName("Func104-UTCID15 normalizeVn of 84901234567 without plus stays invalid")
  void countryCodeWithoutPlus() {
    assertStaysInvalid("84901234567");
  }

  @Test
  @DisplayName("Func104-UTCID16 normalizeVn of 9-digit 090123456 stays invalid")
  void tooShort() {
    assertStaysInvalid("090123456");
  }

  @Test
  @DisplayName("Func104-UTCID17 normalizeVn of 12-digit 090123456789 stays invalid")
  void tooLong() {
    assertStaysInvalid("090123456789");
  }

  @Test
  @DisplayName("Func104-UTCID18 normalizeVn keeps slashes so 0901/234/567 stays invalid")
  void slashes() {
    assertStaysInvalid("0901/234/567");
  }

  @Test
  @DisplayName("Func104-UTCID19 normalizeVn keeps inner plus so 0901+234567 stays invalid")
  void innerPlus() {
    assertStaysInvalid("0901+234567");
  }

  @Test
  @DisplayName("Func104-UTCID20 normalizeVn returns null for null input")
  void nullStaysNull() {
    assertThat(PhoneUtils.normalizeVn(null)).isNull();
  }

  @Test
  @DisplayName("Func104-UTCID21 normalizeVn accepts 11-digit 0901 2345 678 (max length)")
  void elevenDigitsIsMaxValidLength() {
    assertThat(PhoneUtils.normalizeVn("0901 2345 678"))
        .isEqualTo("09012345678")
        .matches(PhoneUtils.VN_PHONE_REGEX);
  }
}
