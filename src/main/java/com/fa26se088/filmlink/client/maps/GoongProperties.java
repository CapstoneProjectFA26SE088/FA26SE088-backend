package com.fa26se088.filmlink.client.maps;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình Goong, prefix {@code filmlink.maps.goong}. {@code apiKey} là bí mật, đọc từ biến môi
 * trường {@code GOONG_API_KEY}; để trống thì app vẫn khởi động, API geocoding trả 503.
 *
 * @param apiKey API key ({@code GOONG_API_KEY}), có thể trống
 * @param baseUrl gốc API ({@code GOONG_BASE_URL})
 * @param connectTimeout thời gian chờ kết nối, mặc định 3 giây
 * @param readTimeout thời gian chờ đọc response, mặc định 5 giây
 */
@ConfigurationProperties(prefix = "filmlink.maps.goong")
public record GoongProperties(
    String apiKey, String baseUrl, Duration connectTimeout, Duration readTimeout) {

  private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

  public GoongProperties {
    connectTimeout = positiveOr(connectTimeout, DEFAULT_CONNECT_TIMEOUT);
    readTimeout = positiveOr(readTimeout, DEFAULT_READ_TIMEOUT);
  }

  public boolean isConfigured() {
    return apiKey != null && !apiKey.isBlank();
  }

  /** {@code toString} mặc định của record in cả key: che đi. */
  @Override
  public String toString() {
    return "GoongProperties[apiKey="
        + (isConfigured() ? "***" : "")
        + ", baseUrl="
        + baseUrl
        + ", connectTimeout="
        + connectTimeout
        + ", readTimeout="
        + readTimeout
        + "]";
  }

  /** Timeout 0 nghĩa là chờ vô hạn, nên không chấp nhận. */
  private static Duration positiveOr(Duration value, Duration fallback) {
    return value == null || value.isZero() || value.isNegative() ? fallback : value;
  }
}
