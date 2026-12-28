package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC65, BR-53: nhắc người bán vào ngày 45, mở cửa sổ lựa chọn 7 ngày khi đến hạn ngày 60 và tự ẩn
 * tin đăng quá hạn phản hồi.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsignmentExpiryJob {

  private final ConsignmentListingService consignmentListingService;

  @Scheduled(cron = "${filmlink.jobs.consignment-expiry.cron:0 0 6 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int processed = consignmentListingService.processConsignmentExpiries();
    log.info("[ConsignmentExpiryJob] Hoàn tất: xử lý {} tin đăng ký gửi.", processed);
  }
}
