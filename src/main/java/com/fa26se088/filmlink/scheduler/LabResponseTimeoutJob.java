package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.order.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * B1-18, BR-39, UC22: huỷ đơn lab không nhận / từ chối trước {@code lab_response_due_at}, hoàn
 * 100% (lý do {@code LAB_NO_RESPONSE}).
 *
 * <p>Gọi {@link ServiceOrderService#cancelLabNoResponseOrders}: mỗi đơn một
 * transaction riêng, idempotent. Chỉ log khi có đơn được xử lý.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LabResponseTimeoutJob {

  private final ServiceOrderService serviceOrderService;

  /** Một lần chạy theo cron (giờ Việt Nam). */
  @Scheduled(zone = "Asia/Ho_Chi_Minh",
      cron = "${filmlink.jobs.lab-response-timeout.cron:0 */5 * * * *}")
  public void run() {
    int processed = serviceOrderService.cancelLabNoResponseOrders();
    if (processed > 0) {
      log.info("[LabResponseTimeoutJob] Đã huỷ {} đơn lab không phản hồi đúng hạn.", processed);
    }
  }
}
