package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.order.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UH-18: huỷ đơn ONLINE chưa thanh toán sau {@code UNPAID_ORDER_AUTO_CANCEL_HOURS} giờ kể từ khi
 * tạo (lý do {@code PAYMENT_EXPIRED}).
 *
 * <p>Gọi {@link ServiceOrderService#cancelUnpaidOverdueOrders}: mỗi đơn một
 * transaction riêng, idempotent. Chỉ log khi có đơn được xử lý.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UnpaidOrderAutoCancelJob {

  private final ServiceOrderService serviceOrderService;

  /** Một lần chạy theo cron (giờ Việt Nam). */
  @Scheduled(zone = "Asia/Ho_Chi_Minh",
      cron = "${filmlink.jobs.unpaid-order-auto-cancel.cron:0 0 * * * *}")
  public void run() {
    int processed = serviceOrderService.cancelUnpaidOverdueOrders();
    if (processed > 0) {
      log.info("[UnpaidOrderAutoCancelJob] Đã huỷ {} đơn ONLINE quá hạn thanh toán.", processed);
    }
  }
}
