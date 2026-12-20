package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC75, BR-65: hằng ngày tạo nghĩa vụ xoá bản sao scan cho đơn đã giao scan, rồi nhắc chủ lab
 * (MSG44) các đơn quá hạn chưa xác nhận.
 *
 * <p>Idempotent: chạy lại trong ngày không tạo trùng, không nhắc trùng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScanRetentionReminderJob {

  private final ScanCopyDeletionService scanCopyDeletionService;

  /** Một lần chạy theo cron (giờ Việt Nam). */
  @Scheduled(zone = "Asia/Ho_Chi_Minh",
      cron = "${filmlink.jobs.scan-retention-reminder.cron:0 0 9 * * *}")
  public void run() {
    int created = scanCopyDeletionService.createMissingObligations();
    int reminded = scanCopyDeletionService.remindDue();
    log.info(
        "[ScanRetentionReminderJob] Đã tạo {} nghĩa vụ xoá bản sao scan, nhắc {} đơn quá hạn.",
        created,
        reminded);
  }
}
