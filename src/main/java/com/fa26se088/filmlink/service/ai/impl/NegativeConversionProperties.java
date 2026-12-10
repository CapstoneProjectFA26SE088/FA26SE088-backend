package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình chuyển âm bản → dương bản (UC78), prefix {@code filmlink.ai.negative}. Chưa có trong
 * {@code application.yml}: mặc định trong code.
 *
 * @param timeout thời gian chờ LLM gợi ý cân bằng màu ở tầng service (mặc định 5 giây, như F-26);
 *     khác timeout chung 20 giây của client
 */
@ConfigurationProperties(prefix = "filmlink.ai.negative")
public record NegativeConversionProperties(Duration timeout) {

  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

  public NegativeConversionProperties {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
  }
}
