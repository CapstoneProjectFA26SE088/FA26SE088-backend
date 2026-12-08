package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.order.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * B1-16, UC29, BR-24: tự đóng đơn ONLINE còn DELIVERED sau {@code ORDER_AUTO_CLOSE_DAYS} ngày
 * kể từ khi lab trả phim, ghi hoa hồng như khi Photographer xác nhận.
 *
 * <p>Gọi {@link ServiceOrderService#autoCloseDeliveredOrders}: mỗi đơn một
 * transaction riêng, idempotent. Chỉ log khi có đơn được xử lý.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAutoCloseJob {

  private final ServiceOrderService serviceOrderService;

  /** Một lần chạy theo cron (giờ Việt Nam). */
  @Scheduled(zone = "Asia/Ho_Chi_Minh",
      cron = "${filmlink.jobs.order-auto-close.cron:0 0 3 * * *}")
  public void run() {
    int processed = serviceOrderService.autoCloseDeliveredOrders();
    if (processed > 0) {
      log.info("[OrderAutoCloseJob] Đã tự đóng {} đơn DELIVERED quá hạn xác nhận.", processed);
    }
  }
}
