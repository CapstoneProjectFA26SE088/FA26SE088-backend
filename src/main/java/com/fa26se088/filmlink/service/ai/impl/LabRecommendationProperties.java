package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình gợi ý lab (UC18), prefix {@code filmlink.ai.recommendation}.
 *
 * @param timeout thời gian chờ LLM viết lý do tối đa ở tầng service (mặc định 1500 ms), để cả
 *     response ≤ 2 giây (NFR-REL-04); khác timeout chung 20 giây của client
 */
@ConfigurationProperties(prefix = "filmlink.ai.recommendation")
public record LabRecommendationProperties(Duration timeout) {

  static final Duration DEFAULT_TIMEOUT = Duration.ofMillis(1500);

  public LabRecommendationProperties {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
  }
}
