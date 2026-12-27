package com.fa26se088.filmlink.scheduler;

import com.fa26se088.filmlink.service.account.UserAccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Wave OTP-1 (AUD-09): job định kỳ dọn dẹp mã OTP và token đặt lại mật khẩu cũ đã hết hạn, đã
 * tiêu thụ hoặc đã bị vô hiệu hoá. Không bao giờ xoá bản ghi còn hiệu lực.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OtpCleanupJob {

  private final UserAccountService userAccountService;

  @Scheduled(cron = "${filmlink.jobs.otp-cleanup.cron:0 30 2 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    int deleted = userAccountService.cleanupExpiredOtpsAndResetTokens();
    log.info("[OtpCleanupJob] Đã dọn dẹp {} bản ghi OTP / reset token hết hạn.", deleted);
  }
}
