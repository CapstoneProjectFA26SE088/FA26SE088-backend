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
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client VNPay 2.1.0: tạo URL thanh toán (đồng bộ {@code vnp_CreateDate}/{@code vnp_ExpireDate}
 * theo giờ {@code Asia/Ho_Chi_Minh}) và xác thực chữ ký HMAC-SHA512 cho Return URL / IPN.
 */
@Component
public class VnPayClient {

  private static final String VERSION = "2.1.0";
  private static final String COMMAND_PAY = "pay";
  private static final String COMMAND_QUERY_DR = "querydr";
  private static final String CURRENCY_VND = "VND";
  private static final String ORDER_TYPE_OTHER = "other";
  private static final String SECURE_HASH = "vnp_SecureHash";
  private static final String SECURE_HASH_TYPE = "vnp_SecureHashType";
  private static final String HMAC_SHA512 = "HmacSHA512";
  private static final String REDACTED = "<REDACTED>";

  /** VNPay yêu cầu thời gian theo giờ Việt Nam, định dạng {@code yyyyMMddHHmmss}. */
  private static final ZoneId VNPAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final DateTimeFormatter VNPAY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

  /** Thời hạn mặc định (phút) chỉ dùng làm fallback khi caller không truyền {@code expiresAt}. */
  private static final long DEFAULT_EXPIRE_MINUTES = 15;

  private final VnPayProperties properties;
  private final Clock clock;
  private final RestClient restClient;

  public VnPayClient(VnPayProperties properties) {
    this(properties, Clock.systemUTC());
  }

  @Autowired
  public VnPayClient(VnPayProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(5));
    factory.setReadTimeout(Duration.ofSeconds(10));
    this.restClient = RestClient.builder().requestFactory(factory).build();
  }

  public boolean isConfigured() {
    return properties.isConfigured();
  }

  public boolean isQueryConfigured() {
    return properties.isQueryConfigured();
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
   * Tạo URL thanh toán VNPay với {@code vnp_CreateDate} và {@code vnp_ExpireDate} bám đúng mốc thời
   * gian đã lưu của giao dịch (để QueryDR khớp {@code vnp_TransactionDate} và không lệch hạn URL,
   * AUD-04). Nếu {@code createdAt} hoặc {@code expiresAt} null thì fallback theo {@link Clock} và
   * {@value #DEFAULT_EXPIRE_MINUTES} phút.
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

  /**
   * UH-19, BE2-14: gọi API VNPay QueryDR đối soát trạng thái giao dịch đang {@code PENDING}. Ký
   * HMAC-SHA512 trên chuỗi phân tách bằng dấu {@code |} và xác thực chữ ký phản hồi; không bao giờ
   * ghi {@code hashSecret} hay {@code vnp_SecureHash} vào log hoặc raw payload.
   */
  public VnPayQueryDrResponse queryTransaction(
      String txnRef, Instant transactionCreatedAt, String orderInfo, String clientIp) {
    String requestId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    String transactionDate =
        (transactionCreatedAt != null
                ? transactionCreatedAt.atZone(VNPAY_ZONE)
                : ZonedDateTime.now(VNPAY_ZONE))
            .format(VNPAY_TIME);
    String createDate = ZonedDateTime.now(VNPAY_ZONE).format(VNPAY_TIME);
    String safeOrderInfo =
        orderInfo != null && !orderInfo.isBlank() ? orderInfo : "QueryDR " + txnRef;
    String safeIp = clientIp != null && !clientIp.isBlank() ? clientIp : "127.0.0.1";

    String hashData =
        buildQueryDrRequestHashData(
            requestId,
            VERSION,
            COMMAND_QUERY_DR,
            properties.tmnCode(),
            txnRef,
            transactionDate,
            createDate,
            safeIp,
            safeOrderInfo);

    Map<String, String> payload = new LinkedHashMap<>();
    payload.put("vnp_RequestId", requestId);
    payload.put("vnp_Version", VERSION);
    payload.put("vnp_Command", COMMAND_QUERY_DR);
    payload.put("vnp_TmnCode", properties.tmnCode());
    payload.put("vnp_TxnRef", txnRef);
    payload.put("vnp_OrderInfo", safeOrderInfo);
    payload.put("vnp_TransactionDate", transactionDate);
    payload.put("vnp_CreateDate", createDate);
    payload.put("vnp_IpAddr", safeIp);
    payload.put(SECURE_HASH, sign(hashData));

    Map<String, Object> responseBody =
        restClient
            .post()
            .uri(properties.apiUrl())
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});

    if (responseBody == null || responseBody.isEmpty()) {
      return new VnPayQueryDrResponse(false, null, null, null, null, null, "{}");
    }

    boolean signatureValid = verifyQueryDrResponseSignature(responseBody);
    String responseCode = strVal(responseBody.get("vnp_ResponseCode"));
    String transactionStatus = strVal(responseBody.get("vnp_TransactionStatus"));
    String transactionNo = strVal(responseBody.get("vnp_TransactionNo"));
    String bankCode = strVal(responseBody.get("vnp_BankCode"));
    Long amountVnd = parseAmountVnd(strVal(responseBody.get("vnp_Amount")));
    String maskedPayload = maskSensitivePayload(responseBody);

    return new VnPayQueryDrResponse(
        signatureValid,
        responseCode,
        transactionStatus,
        transactionNo,
        amountVnd,
        bankCode,
        maskedPayload);
  }

  /** Tạo chuỗi ký chuẩn VNPay QueryDR (phân tách bằng {@code |}). */
  public static String buildQueryDrRequestHashData(
      String requestId,
      String version,
      String command,
      String tmnCode,
      String txnRef,
      String transactionDate,
      String createDate,
      String ipAddr,
      String orderInfo) {
    return String.join(
        "|",
        nonNull(requestId),
        nonNull(version),
        nonNull(command),
        nonNull(tmnCode),
        nonNull(txnRef),
        nonNull(transactionDate),
        nonNull(createDate),
        nonNull(ipAddr),
        nonNull(orderInfo));
  }

  /** Xác thực chữ ký {@code vnp_SecureHash} trong phản hồi VNPay QueryDR. */
  public boolean verifyQueryDrResponseSignature(Map<String, Object> responseBody) {
    String receivedHash = strVal(responseBody.get(SECURE_HASH));
    if (receivedHash == null || receivedHash.isBlank()) {
      return false;
    }
    String hashData =
        String.join(
            "|",
            nonNull(strVal(responseBody.get("vnp_ResponseId"))),
            nonNull(strVal(responseBody.get("vnp_Command"))),
            nonNull(strVal(responseBody.get("vnp_ResponseCode"))),
            nonNull(strVal(responseBody.get("vnp_Message"))),
            nonNull(strVal(responseBody.get("vnp_TmnCode"))),
            nonNull(strVal(responseBody.get("vnp_TxnRef"))),
            nonNull(strVal(responseBody.get("vnp_Amount"))),
            nonNull(strVal(responseBody.get("vnp_BankCode"))),
            nonNull(strVal(responseBody.get("vnp_PayDate"))),
            nonNull(strVal(responseBody.get("vnp_TransactionNo"))),
            nonNull(strVal(responseBody.get("vnp_TransactionType"))),
            nonNull(strVal(responseBody.get("vnp_TransactionStatus"))),
            nonNull(strVal(responseBody.get("vnp_OrderInfo"))),
            nonNull(strVal(responseBody.get("vnp_PromotionCode"))),
            nonNull(strVal(responseBody.get("vnp_PromotionAmount"))));
    String expectedHash = sign(hashData);
    return MessageDigest.isEqual(
        expectedHash.getBytes(StandardCharsets.US_ASCII),
        receivedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
  }

  private static String maskSensitivePayload(Map<String, Object> body) {
    String entries =
        body.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(
                entry -> {
                  String key = entry.getKey();
                  String value =
                      SECURE_HASH.equalsIgnoreCase(key)
                          ? REDACTED
                          : nonNull(strVal(entry.getValue()));
                  return "\"" + escapeJson(key) + "\":\"" + escapeJson(value) + "\"";
                })
            .collect(Collectors.joining(","));
    return "{" + entries + "}";
  }

  private static String escapeJson(String input) {
    return input.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static Long parseAmountVnd(String amountStr) {
    if (amountStr == null || amountStr.isBlank()) {
      return null;
    }
    try {
      return Long.parseLong(amountStr) / 100L;
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static String strVal(Object val) {
    return val == null ? null : String.valueOf(val);
  }

  private static String nonNull(String val) {
    return val == null ? "" : val;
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
