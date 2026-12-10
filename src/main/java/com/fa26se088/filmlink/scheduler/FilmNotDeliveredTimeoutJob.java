package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.order.ServiceOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * B1-19: huỷ đơn SELF_DROP_OFF còn AWAITING_FILM sau {@code SELF_DROPOFF_AUTO_CANCEL_DAYS} ngày
 * kể từ khi lab nhận đơn (lý do {@code FILM_NOT_DELIVERED}). Đơn PICKUP do shipment xử lý.
 *
 * <p>Gọi {@link ServiceOrderService#cancelFilmNotDeliveredOrders}: mỗi đơn một
 * transaction riêng, idempotent. Chỉ log khi có đơn được xử lý.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FilmNotDeliveredTimeoutJob {

  private final ServiceOrderService serviceOrderService;

  /** Một lần chạy theo cron (giờ Việt Nam). */
  @Scheduled(zone = "Asia/Ho_Chi_Minh",
      cron = "${filmlink.jobs.film-not-delivered-timeout.cron:0 0 * * * *}")
  public void run() {
    int processed = serviceOrderService.cancelFilmNotDeliveredOrders();
    if (processed > 0) {
      log.info("[FilmNotDeliveredTimeoutJob] Đã huỷ {} đơn khách không mang phim tới.", processed);
    }
  }
}
