package com.fa26se088.filmlink.client.payment;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Client VNPay 2.1.0: tạo URL thanh toán (đồng bộ {@code vnp_CreateDate}/{@code vnp_ExpireDate}
 * theo giờ {@code Asia/Ho_Chi_Minh}) và xác thực chữ ký HMAC-SHA512 cho Return URL / IPN.
 */
@Component
public class VnPayClient {

  private static final String VERSION = "2.1.0";
  private static final String COMMAND_PAY = "pay";
  private static final String CURRENCY_VND = "VND";
  private static final String ORDER_TYPE_OTHER = "other";
  private static final String SECURE_HASH = "vnp_SecureHash";
  private static final String SECURE_HASH_TYPE = "vnp_SecureHashType";
  private static final String HMAC_SHA512 = "HmacSHA512";

  /** VNPay yêu cầu thời gian theo giờ Việt Nam, định dạng {@code yyyyMMddHHmmss}. */
  private static final ZoneId VNPAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final DateTimeFormatter VNPAY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

  /** Thời hạn mặc định (phút) chỉ dùng làm fallback khi caller không truyền {@code expiresAt}. */
  private static final long DEFAULT_EXPIRE_MINUTES = 15;

  private final VnPayProperties properties;
  private final Clock clock;

  public VnPayClient(VnPayProperties properties) {
    this(properties, Clock.systemUTC());
  }

  @Autowired
  public VnPayClient(VnPayProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
  }

  public boolean isConfigured() {
    return properties.isConfigured();
  }

  public boolean isAllowedReturnUrl(String returnUrl) {
    return properties.isAllowedReturnUrl(returnUrl);
  }

  /**
   * Tạo URL chuyển người dùng sang cổng VNPay.
   *
   * @param txnRef mã giao dịch phía FilmLink, duy nhất trong ngày
   * @param amountVnd số tiền VND (VNPay nhận đơn vị x100)
   * @param orderInfo mô tả giao dịch, không dấu
   * @param bankCode mã ngân hàng, {@code null} để người dùng tự chọn trên cổng
   * @param locale {@code vn} hoặc {@code en}
   * @param clientIp IP của người thanh toán
   */
  public String buildPaymentUrl(
      String txnRef,
      long amountVnd,
      String orderInfo,
      String bankCode,
      String locale,
      String clientIp) {
    return buildPaymentUrl(txnRef, amountVnd, orderInfo, bankCode, locale, clientIp, null);
  }

  /** Như trên, {@code returnUrl} do FE gửi (đã kiểm allowlist); {@code null} thì dùng cấu hình. */
  public String buildPaymentUrl(
      String txnRef,
      long amountVnd,
      String orderInfo,
      String bankCode,
      String locale,
      String clientIp,
      String returnUrl) {
    return buildPaymentUrl(
        txnRef, amountVnd, orderInfo, bankCode, locale, clientIp, returnUrl, null, null);
  }

  /**
   * Tạo URL thanh toán đồng bộ {@code vnp_CreateDate} và {@code vnp_ExpireDate} với mốc thời gian
   * của bản ghi {@code Payment} (AUD-04). Nếu {@code createdAt} hoặc {@code expiresAt} null thì tự
   * fallback theo {@link Clock} và {@value #DEFAULT_EXPIRE_MINUTES} phút.
   */
  public String buildPaymentUrl(
      String txnRef,
      long amountVnd,
      String orderInfo,
      String bankCode,
      String locale,
      String clientIp,
      String returnUrl,
      Instant createdAt,
      Instant expiresAt) {
    Instant effectiveCreated = createdAt != null ? createdAt : clock.instant();
    Instant effectiveExpires =
        expiresAt != null
            ? expiresAt
            : effectiveCreated.plus(Duration.ofMinutes(DEFAULT_EXPIRE_MINUTES));
    ZonedDateTime createTime = effectiveCreated.atZone(VNPAY_ZONE);
    ZonedDateTime expireTime = effectiveExpires.atZone(VNPAY_ZONE);

    SortedMap<String, String> params = new TreeMap<>();
    params.put("vnp_Version", VERSION);
    params.put("vnp_Command", COMMAND_PAY);
    params.put("vnp_TmnCode", properties.tmnCode());
    params.put("vnp_Amount", String.valueOf(Math.multiplyExact(amountVnd, 100L)));
    params.put("vnp_CurrCode", CURRENCY_VND);
    if (bankCode != null && !bankCode.isBlank()) {
      params.put("vnp_BankCode", bankCode);
    }
    params.put("vnp_TxnRef", txnRef);
    params.put("vnp_OrderInfo", orderInfo);
    params.put("vnp_OrderType", ORDER_TYPE_OTHER);
    params.put("vnp_Locale", locale);
    params.put(
        "vnp_ReturnUrl",
        returnUrl != null && !returnUrl.isBlank() ? returnUrl : properties.returnUrl());
    params.put("vnp_IpAddr", clientIp);
    params.put("vnp_CreateDate", createTime.format(VNPAY_TIME));
    params.put("vnp_ExpireDate", expireTime.format(VNPAY_TIME));

    String query = toQueryString(params);
    return properties.payUrl() + "?" + query + "&" + SECURE_HASH + "=" + sign(query);
  }

  /**
   * Kiểm chữ ký các tham số VNPay gửi về (return URL / IPN). So sánh thời gian hằng để tránh lộ
   * chữ ký qua thời gian phản hồi.
   */
  public boolean verifySignature(Map<String, String> vnpParams) {
    String receivedHash = vnpParams.get(SECURE_HASH);
    if (receivedHash == null) {
      return false;
    }
    SortedMap<String, String> params = new TreeMap<>(vnpParams);
    params.remove(SECURE_HASH);
    params.remove(SECURE_HASH_TYPE);
    String expectedHash = sign(toQueryString(params));
    return MessageDigest.isEqual(
        expectedHash.getBytes(StandardCharsets.US_ASCII),
        receivedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
  }

  /** Chuỗi ký và query string của VNPay giống nhau: tham số sắp theo tên, giá trị URL-encode. */
  private static String toQueryString(SortedMap<String, String> params) {
    return params.entrySet().stream()
        .filter(entry -> entry.getValue() != null && !entry.getValue().isEmpty())
        .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
        .collect(Collectors.joining("&"));
  }

  private String sign(String data) {
    try {
      Mac mac = Mac.getInstance(HMAC_SHA512);
      mac.init(
          new SecretKeySpec(properties.hashSecret().getBytes(StandardCharsets.UTF_8), HMAC_SHA512));
      return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Không ký được dữ liệu VNPay", ex);
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.US_ASCII);
  }
}
