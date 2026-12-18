package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.payment.LabSanctionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** UC34, BR-21: hằng ngày đánh giá kỳ nợ hoa hồng quá hạn và áp dụng / nâng mức chế tài 1..3. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommissionDebtSanctionJob {

  private final LabSanctionService labSanctionService;

  @Scheduled(cron = "${filmlink.jobs.commission-debt-sanction.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int updated = labSanctionService.evaluateOverdueSanctions();
    if (updated > 0) {
      log.info("[CommissionDebtSanctionJob] Đã áp dụng / nâng mức chế tài cho {} Film Lab.", updated);
    }
  }
}
