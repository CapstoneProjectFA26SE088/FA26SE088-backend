package com.fa26se088.filmlink.client.delivery;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Cấu hình tích hợp đối tác giao nhận GHN ({@code delivery.ghn.*}).
 *
 * <p>Khóa xác thực webhook được bind từ {@code delivery.ghn.webhook.secret}.
 */
@ConfigurationProperties(prefix = "delivery.ghn")
public record GhnProperties(
    boolean enabled, String baseUrl, String token, String shopId, Webhook webhook) {

  /** Constructor chính cho Spring Boot ConfigurationProperties binding. */
  @ConstructorBinding
  public GhnProperties {}

  /** Constructor tương thích ngược cho unit test truyền trực tiếp {@code webhookSecret}. */
  public GhnProperties(
      boolean enabled, String baseUrl, String token, String shopId, String webhookSecret) {
    this(enabled, baseUrl, token, shopId, new Webhook(webhookSecret));
  }

  /** Trả về khóa xác thực webhook (có thể {@code null} hoặc rỗng khi chưa cấu hình). */
  public String webhookSecret() {
    return webhook == null ? null : webhook.secret();
  }

  /** Cấu hình xác thực webhook GHN ({@code delivery.ghn.webhook.*}). */
  public record Webhook(String secret) {}
}
