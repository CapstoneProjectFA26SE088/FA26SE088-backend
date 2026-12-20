package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.payment.LabSanctionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** BR-22: hằng ngày lúc 08:00 giờ VN gửi thông báo nhắc nợ tự động vào các ngày quá hạn 1, 5, 8. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommissionDebtReminderJob {

  private final LabSanctionService labSanctionService;

  @Scheduled(cron = "${filmlink.jobs.commission-debt-reminder.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int sent = labSanctionService.sendDueAutoReminders();
    if (sent > 0) {
      log.info("[CommissionDebtReminderJob] Đã gửi {} nhắc nợ tự động.", sent);
    }
  }
}
