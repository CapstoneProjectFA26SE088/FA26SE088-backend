package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.ai.FilmSimulationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * BR-70 (UC76): xoá ảnh giả lập film đã quá 24 giờ (blob + dòng {@code film_simulations}), mỗi lần
 * tối đa 500. Idempotent; chỉ log khi có bản ghi bị xoá.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FilmSimulationCleanupJob {

  private final FilmSimulationService filmSimulationService;

  @Scheduled(cron = "${filmlink.jobs.film-simulation-cleanup.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int deleted = filmSimulationService.deleteExpired();
    if (deleted > 0) {
      log.info("[FilmSimulationCleanupJob] Đã xoá {} ảnh giả lập hết hạn.", deleted);
    }
  }
}
