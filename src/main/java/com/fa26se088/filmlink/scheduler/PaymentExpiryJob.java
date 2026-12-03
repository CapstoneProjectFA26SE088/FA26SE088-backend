package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.payment.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC30: chuyển các lượt thanh toán đơn dịch vụ đã quá hạn link mà chưa có IPN sang {@code EXPIRED}.
 * Không huỷ đơn: việc huỷ đơn chưa thanh toán sau 24 giờ thuộc domain order (UH-18).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentExpiryJob {

  private final PaymentService paymentService;

  @Scheduled(
      cron = "${filmlink.jobs.payment-expiry.cron:0 */1 * * * *}",
      zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int expired = paymentService.expireStalePendingPayments();
    log.info("[PaymentExpiryJob] Hoàn tất: {} lượt thanh toán hết hạn.", expired);
  }
}