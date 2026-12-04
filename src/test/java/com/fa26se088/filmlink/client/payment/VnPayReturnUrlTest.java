package com.fa26se088.filmlink.client.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class VnPayReturnUrlTest {

  private static final String PAY_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
  private static final String DEFAULT_RETURN = "https://api.example.test/api/v1/payments/vnpay/return";
  private static final String WEB_RETURN = "https://web.example.test/payments/vnpay-return";

  private final VnPayProperties properties =
      new VnPayProperties(
          "TESTCODE",
          "test-only-secret",
          PAY_URL,
          DEFAULT_RETURN,
          "http://localhost:3000/payments/vnpay-return, " + WEB_RETURN);
  private final VnPayClient client = new VnPayClient(properties);

  @Test
  @DisplayName("P-06 returnUrl trong allowlist được đưa vào vnp_ReturnUrl")
  void allowedReturnUrlIsUsedInPaymentUrl() {
    String url =
        client.buildPaymentUrl("TXN1", 100_000L, "Thanh toan", null, "vn", "127.0.0.1", WEB_RETURN);

    assertThat(queryOf(url)).containsEntry("vnp_ReturnUrl", WEB_RETURN);
    assertThat(client.verifySignature(queryOf(url))).isTrue();
  }

  @Test
  @DisplayName("P-06 không gửi returnUrl thì dùng cấu hình mặc định")
  void missingReturnUrlFallsBackToConfiguredUrl() {
    String withNull =
        client.buildPaymentUrl("TXN2", 100_000L, "Thanh toan", null, "vn", "127.0.0.1", null);
    String legacy = client.buildPaymentUrl("TXN3", 100_000L, "Thanh toan", null, "vn", "127.0.0.1");

    assertThat(queryOf(withNull)).containsEntry("vnp_ReturnUrl", DEFAULT_RETURN);
    assertThat(queryOf(legacy)).containsEntry("vnp_ReturnUrl", DEFAULT_RETURN);
  }

  @Test
  @DisplayName("P-06 allowlist so khớp scheme, host, port, path và bỏ qua query")
  void allowlistMatchesExactlyIgnoringQuery() {
    assertThat(properties.isAllowedReturnUrl(WEB_RETURN)).isTrue();
    assertThat(properties.isAllowedReturnUrl(WEB_RETURN + "?from=app#x")).isTrue();
    assertThat(properties.isAllowedReturnUrl("https://WEB.example.test:443/payments/vnpay-return"))
        .isTrue();
    assertThat(properties.isAllowedReturnUrl("http://localhost:3000/payments/vnpay-return"))
        .isTrue();

    assertThat(properties.isAllowedReturnUrl("https://evil.example.test/payments/vnpay-return"))
        .isFalse();
    assertThat(properties.isAllowedReturnUrl("http://web.example.test/payments/vnpay-return"))
        .isFalse();
    assertThat(properties.isAllowedReturnUrl("https://web.example.test/other")).isFalse();
    assertThat(properties.isAllowedReturnUrl("https://web.example.test:8443/payments/vnpay-return"))
        .isFalse();
    assertThat(properties.isAllowedReturnUrl("https://user@web.example.test/payments/vnpay-return"))
        .isFalse();
    assertThat(properties.isAllowedReturnUrl("javascript:alert(1)")).isFalse();
    assertThat(properties.isAllowedReturnUrl("not a url")).isFalse();
    assertThat(properties.isAllowedReturnUrl(null)).isFalse();
    assertThat(properties.isAllowedReturnUrl("")).isFalse();
  }

  @Test
  @DisplayName("P-06 allowlist rỗng từ chối mọi returnUrl")
  void emptyAllowlistRejectsEverything() {
    VnPayProperties none = new VnPayProperties("T", "S", PAY_URL, DEFAULT_RETURN);

    assertThat(none.isAllowedReturnUrl(WEB_RETURN)).isFalse();
  }

  private static Map<String, String> queryOf(String url) {
    String query = URI.create(url).getRawQuery();
    return Arrays.stream(query.split("&"))
        .map(pair -> pair.split("=", 2))
        .collect(
            Collectors.toMap(
                pair -> pair[0],
                pair -> URLDecoder.decode(pair.length > 1 ? pair[1] : "", StandardCharsets.UTF_8)));
  }
}
