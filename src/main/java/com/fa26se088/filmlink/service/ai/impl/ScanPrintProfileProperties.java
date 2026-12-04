package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình profile scan + in (UC77), prefix {@code filmlink.ai.profile}.
 *
 * @param timeout thời gian chờ LLM tối đa ở tầng service (mặc định 5 giây); khác timeout chung 20
 *     giây của client
 */
@ConfigurationProperties(prefix = "filmlink.ai.profile")
public record ScanPrintProfileProperties(Duration timeout) {

  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

  public ScanPrintProfileProperties {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
  }
}
