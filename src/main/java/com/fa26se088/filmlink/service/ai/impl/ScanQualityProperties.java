package com.fa26se088.filmlink.service.ai.impl;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình chấm chất lượng scan (UC57), prefix {@code filmlink.ai.scan-quality}. Bật / tắt và hạn mức
 * nằm ở {@code system_parameters} để Admin đổi được. Giá trị thiếu hoặc không hợp lệ dùng mặc định.
 *
 * @param llmTimeout thời gian chờ LLM xác nhận lại một ảnh (mặc định 20 giây: chạy nền, ảnh chi tiết
 *     cao trả lời chậm hơn)
 * @param llmModel model LLM dùng riêng cho UC57 (mặc định {@code gpt-6-luna})
 * @param imageDetail độ chi tiết ảnh gửi LLM: {@code low}, {@code high}, {@code auto} (mặc định {@code
 *     high})
 * @param imageEdgePx cạnh dài (px) của ảnh gửi LLM (mặc định 1024)
 */
@ConfigurationProperties(prefix = "filmlink.ai.scan-quality")
public record ScanQualityProperties(
    Duration llmTimeout, String llmModel, String imageDetail, Integer imageEdgePx) {

  public static final Duration DEFAULT_LLM_TIMEOUT = Duration.ofSeconds(20);
  public static final String DEFAULT_LLM_MODEL = "gpt-6-luna";
  public static final String DEFAULT_IMAGE_DETAIL = "high";
  public static final int DEFAULT_IMAGE_EDGE_PX = 1024;

  public ScanQualityProperties {
    if (llmTimeout == null || llmTimeout.isZero() || llmTimeout.isNegative()) {
      llmTimeout = DEFAULT_LLM_TIMEOUT;
    }
    if (llmModel == null || llmModel.isBlank()) {
      llmModel = DEFAULT_LLM_MODEL;
    }
    if (imageDetail == null || imageDetail.isBlank()) {
      imageDetail = DEFAULT_IMAGE_DETAIL;
    }
    if (imageEdgePx == null || imageEdgePx <= 0) {
      imageEdgePx = DEFAULT_IMAGE_EDGE_PX;
    }
  }
}
