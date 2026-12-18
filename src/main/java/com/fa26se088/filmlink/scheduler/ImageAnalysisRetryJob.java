package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC40, UH-08: thử lại phân tích ảnh lỗi. Mỗi lần lấy tối đa 50 dòng {@code RETRYING} (và {@code
 * PENDING} bị bỏ dở quá 15 phút), cũ nhất trước; lỗi quá {@code
 * filmlink.ai.image-analysis.max-attempts} lần → {@code FAILED}. Sau đó bổ sung embedding
 * còn thiếu của các dòng {@code COMPLETED}. Cả hai phần chung giới hạn 30 giây. Chỉ log khi có xử
 * lý.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageAnalysisRetryJob {

  private final ImageAnalysisService imageAnalysisService;

  @Scheduled(cron = "${filmlink.jobs.image-analysis-retry.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int processed = imageAnalysisService.retryQueued();
    if (processed > 0) {
      log.info(
          "[ImageAnalysisRetryJob] Đã thử lại / bổ sung embedding {} phân tích ảnh.", processed);
    }
  }
}
