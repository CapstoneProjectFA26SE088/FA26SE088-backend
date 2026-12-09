package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình phân tích ảnh (UC40), prefix {@code filmlink.ai.image-analysis}.
 *
 * @param timeout thời gian chờ LLM vision mỗi ảnh (mặc định 8 giây: chạy nền, không có người chờ)
 * @param maxAttempts số lần thử tối đa; lỗi lần thứ {@code maxAttempts} → {@code FAILED} (mặc định
 *     3)
 * @param autoAnalyze {@code true} (mặc định) thì phân tích ngay khi lab thêm ảnh xem trước. Profile
 *     test đặt {@code false} để test của domain khác không sinh dòng {@code image_analyses}
 */
@ConfigurationProperties(prefix = "filmlink.ai.image-analysis")
public record ImageAnalysisProperties(Duration timeout, Integer maxAttempts, Boolean autoAnalyze) {

  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(8);
  static final int DEFAULT_MAX_ATTEMPTS = 3;

  public ImageAnalysisProperties {
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
    if (maxAttempts == null || maxAttempts < 1) {
      maxAttempts = DEFAULT_MAX_ATTEMPTS;
    }
    if (autoAnalyze == null) {
      autoAnalyze = Boolean.TRUE;
    }
  }
}
