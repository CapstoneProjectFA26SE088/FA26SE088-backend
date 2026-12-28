package com.fa26se088.filmlink.client.payment;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Cấu hình VNPay, prefix {@code filmlink.vnpay}. {@code tmnCode} và {@code hashSecret} là bí mật,
 * chỉ đọc từ biến môi trường, không có giá trị mặc định.
 *
 * @param tmnCode mã website do VNPay cấp ({@code VNPAY_TMN_CODE})
 * @param hashSecret khoá ký HMAC-SHA512 ({@code VNPAY_HASH_SECRET})
 * @param payUrl URL cổng thanh toán (mặc định sandbox)
 * @param returnUrl URL VNPay chuyển trình duyệt về sau khi thanh toán ({@code VNPAY_RETURN_URL})
 * @param allowedReturnUrls danh sách return URL FE được phép gửi, phân tách bằng dấu phẩy
 */
@ConfigurationProperties(prefix = "filmlink.vnpay")
public record VnPayProperties(
    String tmnCode,
    String hashSecret,
    String payUrl,
    String apiUrl,
    String returnUrl,
    String allowedReturnUrls) {

  /** Constructor dùng để Spring Boot gắn cấu hình {@code filmlink.vnpay}. */
  @ConstructorBinding
  public VnPayProperties {}

  public VnPayProperties(
      String tmnCode,
      String hashSecret,
      String payUrl,
      String returnUrl,
      String allowedReturnUrls) {
    this(
        tmnCode,
        hashSecret,
        payUrl,
        "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction",
        returnUrl,
        allowedReturnUrls);
  }

  public VnPayProperties(String tmnCode, String hashSecret, String payUrl, String returnUrl) {
    this(tmnCode, hashSecret, payUrl, returnUrl, "");
  }

  /**
   * URL do FE gửi lên chỉ được dùng khi trùng chính xác scheme, host, port và path với một mục
   * trong {@code allowedReturnUrls} (phân tách bằng dấu phẩy); query và fragment bị bỏ qua.
   */
  public boolean isAllowedReturnUrl(String candidate) {
    String normalized = normalize(candidate);
    if (normalized == null || !hasText(allowedReturnUrls)) {
      return false;
    }
    for (String entry : allowedReturnUrls.split(",")) {
      if (normalized.equals(normalize(entry.strip()))) {
        return true;
      }
    }
    return false;
  }

  private static String normalize(String url) {
    if (!hasText(url)) {
      return null;
    }
    try {
      URI uri = new URI(url.strip());
      String scheme = uri.getScheme();
      String host = uri.getHost();
      if (scheme == null || host == null || uri.getUserInfo() != null) {
        return null;
      }
      String lowerScheme = scheme.toLowerCase(Locale.ROOT);
      if (!lowerScheme.equals("http") && !lowerScheme.equals("https")) {
        return null;
      }
      int port = uri.getPort();
      if (port == -1) {
        port = lowerScheme.equals("https") ? 443 : 80;
      }
      String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
      return lowerScheme + "://" + host.toLowerCase(Locale.ROOT) + ":" + port + path;
    } catch (URISyntaxException ex) {
      return null;
    }
  }

  /** Đủ cấu hình để tạo URL thanh toán. */
  public boolean isConfigured() {
    return hasText(tmnCode) && hasText(hashSecret) && hasText(payUrl) && hasText(returnUrl);
  }

  /** Đủ cấu hình để gọi API đối soát QueryDR. */
  public boolean isQueryConfigured() {
    return hasText(tmnCode) && hasText(hashSecret) && hasText(apiUrl);
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
