package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.marketplace.ConsignmentInspectionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UH-43, P-13: đánh dấu {@code MISSED} các lịch hẹn ký gửi {@code BOOKED} quá 24 giờ sau khung giờ
 * hẹn mà người bán không mang thiết bị tới Lab.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ConsignmentBookingMissedJob {

  private final ConsignmentInspectionService consignmentInspectionService;

  @Scheduled(cron = "${filmlink.jobs.consignment-booking-missed.cron}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int missed = consignmentInspectionService.markMissedBookings();
    log.info(
        "[ConsignmentBookingMissedJob] Hoàn tất: đánh dấu MISSED {} lịch hẹn ký gửi quá hạn.",
        missed);
  }
}
