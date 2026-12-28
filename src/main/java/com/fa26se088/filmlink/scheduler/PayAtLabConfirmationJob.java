package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UC31, UH-22: nhắc Photographer xác nhận bản ghi thu tiền tại lab (ngày 1, 3, 6) và cảnh báo
 * Admin 1 lần khi quá hạn {@code confirmation_due_at}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PayAtLabConfirmationJob {

  private final OrderPayAtLabPaymentService orderPayAtLabPaymentService;

  @Scheduled(cron = "${filmlink.jobs.pay-at-lab-confirmation.cron:0 0 9 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int processed = orderPayAtLabPaymentService.processConfirmationReminders();
    log.info("[PayAtLabConfirmationJob] Hoàn tất: {} bản ghi PAY_AT_LAB đã được nhắc/cảnh báo.", processed);
  }
}
