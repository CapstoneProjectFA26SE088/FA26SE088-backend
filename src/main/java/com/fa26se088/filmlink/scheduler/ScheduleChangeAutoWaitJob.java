package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC72, BR-62, UH-53: lượt đổi lịch cần khách trả lời đã quá hạn (48 giờ) mà khách chưa chọn thì
 * hệ thống tự ghi {@code WAIT}, ghi audit và báo khách, báo lab. Chạy lại không ghi lần hai.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduleChangeAutoWaitJob {

  private final ScheduleChangeService scheduleChangeService;

  @Scheduled(cron = "${filmlink.jobs.schedule-change-auto-wait.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int accepted = scheduleChangeService.autoAcceptOverdue();
    log.info(
        "[ScheduleChangeAutoWaitJob] Hoàn tất: tự chấp nhận {} lượt đổi lịch quá hạn trả lời.",
        accepted);
  }
}
