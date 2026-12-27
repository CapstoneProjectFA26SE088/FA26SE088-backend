package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.machine.OrderDeadlineAlertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UH-14, BR-60: mỗi sáng nhắc chủ lab các đơn quá ngày hẹn trả hoặc có nguy cơ trễ, báo Admin khi
 * đơn vừa quá hạn. Idempotent: chạy lại trong ngày không nhắc trùng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderDeadlineAlertJob {

  private final OrderDeadlineAlertService orderDeadlineAlertService;

  @Scheduled(cron = "${filmlink.jobs.order-deadline-alert.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int reminded = orderDeadlineAlertService.sendDueAlerts();
    log.info(
        "[OrderDeadlineAlertJob] Hoàn tất: nhắc {} đơn quá hạn hoặc có nguy cơ trễ.", reminded);
  }
}
