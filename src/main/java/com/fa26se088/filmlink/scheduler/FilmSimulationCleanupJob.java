package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.ai.FilmSimulationService;
import com.fa26se088.filmlink.service.ai.NegativeConversionService;
import com.fa26se088.filmlink.service.ai.NegativeConversionService.CleanupResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * BR-70: dọn ảnh tạm của các tính năng AI xử lý ảnh sau 24 giờ, mỗi loại tối đa 500 dòng mỗi lần.
 * Idempotent; chỉ log khi có xoá.
 *
 * <ul>
 *   <li>F-25 (UC76): ảnh giả lập film quá hạn → xoá blob + dòng {@code film_simulations}.
 *   <li>F-27 (UC78, BR-72): bản chuyển âm bản <b>chưa lưu</b> quá hạn → xoá ảnh trung tính, ảnh gợi
 *       ý và dòng {@code negative_conversions}; bản <b>đã lưu</b> quá hạn → chỉ xoá hai ảnh tạm,
 *       giữ bản đã lưu.
 * </ul>
 *
 * <p>Giữ tên lớp và cron key {@code filmlink.jobs.film-simulation-cleanup} của B1-08.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FilmSimulationCleanupJob {

  private final FilmSimulationService filmSimulationService;
  private final NegativeConversionService negativeConversionService;

  @Scheduled(cron = "${filmlink.jobs.film-simulation-cleanup.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int deleted = filmSimulationService.deleteExpired();
    if (deleted > 0) {
      log.info("[FilmSimulationCleanupJob] Đã xoá {} ảnh giả lập hết hạn.", deleted);
    }
    CleanupResult conversions = negativeConversionService.deleteExpired();
    if (!conversions.isEmpty()) {
      log.info(
          "[FilmSimulationCleanupJob] Chuyển âm bản: xoá {} bản chưa lưu, dọn ảnh tạm của {} bản"
              + " đã lưu.",
          conversions.deletedUnsaved(),
          conversions.trimmedSaved());
    }
  }
}
