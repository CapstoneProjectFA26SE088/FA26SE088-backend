package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.marketplace.ConsignmentSaleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC62, UH-46: nhả tin ký gửi bị khoá khi người mua bỏ trang thanh toán. Mỗi lần chạy huỷ các giao
 * dịch {@code AWAITING_PAYMENT} đã quá hạn thanh toán.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsignmentSaleExpiryJob {

  private final ConsignmentSaleService consignmentSaleService;

  @Scheduled(
      cron = "${filmlink.jobs.consignment-sale-expiry.cron:0 */1 * * * *}",
      zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int expired = consignmentSaleService.expireUnpaidSales();
    log.info("[ConsignmentSaleExpiryJob] Hoàn tất: huỷ {} giao dịch quá hạn thanh toán.", expired);
  }
}
