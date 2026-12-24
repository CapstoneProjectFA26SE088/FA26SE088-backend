package com.fa26se088.filmlink.client.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class VnPayClientTest {

  /** Khoá giả chỉ dùng trong test, không phải bí mật VNPay. */
  private static final VnPayProperties PROPERTIES =
      new VnPayProperties(
          "TESTCODE",
          "test-only-hash-secret",
          "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
          "http://localhost:5173/payment-result");

  private final VnPayClient client = new VnPayClient(PROPERTIES);

  @Test
  void builtUrlCarriesValidSignature() {
    String url = client.buildPaymentUrl("ABC123", 150_000, "Thanh toan thu", null, "vn", "127.0.0.1");

    Map<String, String> params = queryParams(url);
    assertThat(params).containsEntry("vnp_Amount", "15000000").containsEntry("vnp_TxnRef", "ABC123");
    assertThat(client.verifySignature(params)).isTrue();
  }

  @Test
  void tamperedParameterFailsSignature() {
    Map<String, String> params =
        queryParams(client.buildPaymentUrl("ABC123", 150_000, "Thanh toan thu", null, "vn", "127.0.0.1"));
    params.put("vnp_Amount", "100");

    assertThat(client.verifySignature(params)).isFalse();
  }

  @Test
  void notConfiguredWhenSecretMissing() {
    VnPayClient unconfigured =
        new VnPayClient(new VnPayProperties("", "", PROPERTIES.payUrl(), ""));

    assertThat(unconfigured.isConfigured()).isFalse();
    assertThat(client.isConfigured()).isTrue();
  }

  @Test
  void reusedPendingLinkPreservesOriginalCreateAndExpireDatesInHoChiMinhZone() {
    Instant createdAt = Instant.parse("2026-11-12T10:00:00Z"); // 17:00:00 +07
    Instant expiresAt = Instant.parse("2026-11-12T10:15:00Z"); // 17:15:00 +07

    String url =
        client.buildPaymentUrl(
            "TXN_REUSE", 250_000, "Thanh toan don", null, "vn", "127.0.0.1", null, createdAt, expiresAt);

    Map<String, String> params = queryParams(url);
    assertThat(params)
        .containsEntry("vnp_CreateDate", "20261112170000")
        .containsEntry("vnp_ExpireDate", "20261112171500");
    assertThat(client.verifySignature(params)).isTrue();
  }

  @Test
  @DisplayName(
      "B4-01 buildPaymentUrl formats vnp_CreateDate and vnp_ExpireDate from payment instants in"
          + " Asia/Ho_Chi_Minh")
  void buildPaymentUrl_usesPaymentCreatedAtAndExpiresAtInVietnamTime() {
    Instant createdAt = Instant.parse("2026-12-23T08:15:30Z");
    Instant expiresAt = Instant.parse("2026-12-23T08:45:30Z");

    String url =
        client.buildPaymentUrl(
            "TXN_B4_01", 200_000, "Thanh toan don #1", null, "vn", "127.0.0.1", null, createdAt, expiresAt);

    Map<String, String> params = queryParams(url);
    assertThat(params).containsEntry("vnp_CreateDate", "20261223151530");
    assertThat(params).containsEntry("vnp_ExpireDate", "20261223154530");
    assertThat(client.verifySignature(params)).isTrue();
  }

  @Test
  @DisplayName("B4-02 buildPaymentUrl falls back to createdAt + 15m when expiresAt is null")
  void buildPaymentUrl_nullExpiresAt_fallsBackToFifteenMinutesAfterCreatedAt() {
    Instant createdAt = Instant.parse("2026-12-23T17:50:00Z");

    String url =
        client.buildPaymentUrl(
            "TXN_B4_02", 100_000, "Thanh toan don #2", null, "vn", "127.0.0.1", null, createdAt, null);

    Map<String, String> params = queryParams(url);
    assertThat(params).containsEntry("vnp_CreateDate", "20261224005000");
    assertThat(params).containsEntry("vnp_ExpireDate", "20261224010500");
    assertThat(client.verifySignature(params)).isTrue();
  }

  private static Map<String, String> queryParams(String url) {
    return Arrays.stream(URI.create(url).getRawQuery().split("&"))
        .map(pair -> pair.split("=", 2))
        .collect(
            Collectors.toMap(
                pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8),
                (a, b) -> b,
                HashMap::new));
  }
}
