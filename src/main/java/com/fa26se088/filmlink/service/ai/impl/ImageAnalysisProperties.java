package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình phân tích ảnh (UC40), prefix {@code filmlink.ai.image-analysis}.
 *
 * @param timeout thời gian chờ LLM vision mỗi ảnh (mặc định 8 giây: chạy nền, không có người chờ)
 * @param maxAttempts số lần thử tối đa; lỗi lần thứ {@code maxAttempts} → {@code FAILED} (mặc định
 *     3)
 * @param enabled công tắc của cả tính năng ({@code IMAGE_ANALYSIS_ENABLED}, mặc định {@code
 *     false}). Tắt thì không có đường nào gọi LLM: không phân tích khi lab thêm ảnh, job thử lại
 *     không chạy, API yêu cầu phân tích trả 503; xem và xác nhận kết quả đã có vẫn dùng được
 */
@ConfigurationProperties(prefix = "filmlink.ai.image-analysis")
public record ImageAnalysisProperties(Duration timeout, Integer maxAttempts, Boolean enabled) {

  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(8);
  static final int DEFAULT_MAX_ATTEMPTS = 3;

  public ImageAnalysisProperties {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
    if (maxAttempts == null || maxAttempts < 1) {
      maxAttempts = DEFAULT_MAX_ATTEMPTS;
    }
    if (enabled == null) {
      enabled = Boolean.FALSE;
    }
  }
}
