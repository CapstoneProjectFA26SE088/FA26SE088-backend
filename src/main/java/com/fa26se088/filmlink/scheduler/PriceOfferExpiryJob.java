package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC47, UH-45: hết hạn các đề xuất giá ký gửi quá 72 giờ chưa có phản hồi; chuyển thiết bị về trạng
 * thái {@code AWAITING_COLLECTION}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PriceOfferExpiryJob {

  private final ConsignmentListingService consignmentListingService;

  @Scheduled(cron = "${filmlink.jobs.price-offer-expiry.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int expired = consignmentListingService.expireOverdueOffers();
    log.info("[PriceOfferExpiryJob] Hoàn tất: hết hạn {} đề xuất giá ký gửi quá hạn.", expired);
  }
}
