package com.fa26se088.filmlink.config;

import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình vòng đời OTP và token đặt lại mật khẩu ({@code filmlink.otp.*}).
 *
 * <p>Tất cả giá trị phải dương ({@code > 0}); nếu cấu hình sai, ứng dụng dừng ngay khi khởi động.
 */
@Validated
@ConfigurationProperties(prefix = "filmlink.otp")
public record OtpProperties(
    @Positive int ttlMinutes,
    @Positive int resendCooldownSeconds,
    @Positive int windowMinutes,
    @Positive int maxResendsPerWindow,
    @Positive int maxFailedAttempts,
    @Positive int resetTokenTtlMinutes,
    @Positive int retentionDays) {

  public static OtpProperties defaults() {
    return new OtpProperties(5, 60, 15, 3, 5, 15, 7);
  }

  public Duration ttl() {
    return Duration.ofMinutes(ttlMinutes);
  }

  public Duration window() {
    return Duration.ofMinutes(windowMinutes);
  }

  public Duration resetTokenTtl() {
    return Duration.ofMinutes(resetTokenTtlMinutes);
  }

  public Duration retention() {
    return Duration.ofDays(retentionDays);
  }
}
