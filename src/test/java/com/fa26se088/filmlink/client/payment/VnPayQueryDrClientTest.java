package com.fa26se088.filmlink.client.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Unit tests cho P13 · VNPay QueryDR signature generation & verification (UH-19, BE2-14). */
class VnPayQueryDrClientTest {

  private static final String SECRET = "TEST_SECRET_KEY_FOR_VNPAY_QUERYDR_123456";

  @Test
  @DisplayName("P13-04 buildQueryDrRequestHashData joins exact 9 fields with pipe delimiter")
  void buildRequestHashDataFormat() {
    String data =
        VnPayClient.buildQueryDrRequestHashData(
            "REQ123",
            "2.1.0",
            "querydr",
            "TMN01",
            "TXN999",
            "20261224100000",
            "20261224102000",
            "127.0.0.1",
            "Doi soat TXN999");

    assertThat(data)
        .isEqualTo(
            "REQ123|2.1.0|querydr|TMN01|TXN999|20261224100000|20261224102000|127.0.0.1|Doi soat TXN999");
  }

  @Test
  @DisplayName("P13-05 verifyQueryDrResponseSignature accepts valid HMAC-SHA512 and rejects tampered")
  void verifyResponseSignatureValidAndInvalid() throws Exception {
    VnPayProperties props =
        new VnPayProperties(
            "TMN01",
            SECRET,
            "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
            "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction",
            "http://localhost:3000/return",
            "");
    VnPayClient client = new VnPayClient(props);

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("vnp_ResponseId", "RSP001");
    body.put("vnp_Command", "querydr");
    body.put("vnp_ResponseCode", "00");
    body.put("vnp_Message", "Success");
    body.put("vnp_TmnCode", "TMN01");
    body.put("vnp_TxnRef", "TXN999");
    body.put("vnp_Amount", "15000000");
    body.put("vnp_BankCode", "NCB");
    body.put("vnp_PayDate", "20261224100500");
    body.put("vnp_TransactionNo", "14567890");
    body.put("vnp_TransactionType", "01");
    body.put("vnp_TransactionStatus", "00");
    body.put("vnp_OrderInfo", "Thanh toan");
    body.put("vnp_PromotionCode", "");
    body.put("vnp_PromotionAmount", "");

    String hashData =
        "RSP001|querydr|00|Success|TMN01|TXN999|15000000|NCB|20261224100500|14567890|01|00|Thanh toan||";
    Mac mac = Mac.getInstance("HmacSHA512");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
    String validHash = HexFormat.of().formatHex(mac.doFinal(hashData.getBytes(StandardCharsets.UTF_8)));

    body.put("vnp_SecureHash", validHash);
    assertThat(client.verifyQueryDrResponseSignature(body)).isTrue();

    body.put("vnp_Amount", "99999900");
    assertThat(client.verifyQueryDrResponseSignature(body)).isFalse();
  }
}
