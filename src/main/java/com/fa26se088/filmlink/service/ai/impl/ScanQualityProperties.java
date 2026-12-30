package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình chấm chất lượng scan (UC57), prefix {@code filmlink.ai.scan-quality}. Bật / tắt và hạn mức
 * nằm ở {@code system_parameters} để Admin đổi được.
 *
 * @param llmTimeout thời gian chờ LLM xác nhận lại một ảnh (mặc định 10 giây: chạy nền)
 */
@ConfigurationProperties(prefix = "filmlink.ai.scan-quality")
public record ScanQualityProperties(Duration llmTimeout) {

  static final Duration DEFAULT_LLM_TIMEOUT = Duration.ofSeconds(10);

  public ScanQualityProperties {
    if (llmTimeout == null || llmTimeout.isZero() || llmTimeout.isNegative()) {
      llmTimeout = DEFAULT_LLM_TIMEOUT;
    }
  }
}
