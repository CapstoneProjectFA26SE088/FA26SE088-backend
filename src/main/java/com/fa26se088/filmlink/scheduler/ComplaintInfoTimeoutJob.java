package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.moderation.ComplaintService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** UC52: chuyển các khiếu nại {@code AWAITING_INFORMATION} quá hạn 7 ngày về {@code OPEN}. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ComplaintInfoTimeoutJob {

  private final ComplaintService complaintService;

  @Scheduled(cron = "${filmlink.jobs.complaint-information-timeout.cron:0 0 * * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int reopened = complaintService.processExpiredInformationRequests();
    log.info(
        "[ComplaintInfoTimeoutJob] Hoàn tất: {} khiếu nại quá hạn bổ sung thông tin đã về OPEN.",
        reopened);
  }
}
