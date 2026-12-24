package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.payment.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * UH-19, BE2-14: đối soát định kỳ các giao dịch VNPay đang {@code PENDING} quá 15 phút bằng API
 * QueryDR để xử lý trường hợp mất IPN.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReconciliationJob {

  private final PaymentService paymentService;

  @Scheduled(cron = "${filmlink.jobs.payment-reconciliation.cron:0 */15 * * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int reconciled = paymentService.reconcilePendingVnPayPayments();
    log.info(
        "[PaymentReconciliationJob] Hoàn tất: đối soát và chốt trạng thái {} giao dịch VNPay.",
        reconciled);
  }
}
