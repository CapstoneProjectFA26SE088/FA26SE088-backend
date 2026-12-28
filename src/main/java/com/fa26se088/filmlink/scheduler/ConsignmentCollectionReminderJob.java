package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.marketplace.ConsignmentCollectionReminderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Non-Screen #28, UH-47: nhắc người mua đến nhận thiết bị ký gửi đã thanh toán ONLINE (ngày 7,
 * ngày 12) và cảnh báo Admin 1 lần ở ngày 14.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsignmentCollectionReminderJob {

  private final ConsignmentCollectionReminderService reminderService;

  @Scheduled(cron = "${filmlink.jobs.consignment-collection-reminder.cron:0 0 10 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int processed = reminderService.processUncollectedReminders();
    log.info(
        "[ConsignmentCollectionReminderJob] Hoàn tất: gửi {} nhắc nhở / cảnh báo giao dịch ký gửi chưa nhận.",
        processed);
  }
}
