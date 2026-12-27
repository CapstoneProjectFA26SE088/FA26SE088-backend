package com.fa26se088.filmlink.client.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Bản mock của {@link EmailClient}: ghi email (kể cả mã OTP) ra log thay vì gửi thật.
 *
 * <p>Chỉ được tạo khi {@code filmlink.mail.provider=log} và đang chạy ở profile {@code local},
 * {@code dev} hoặc {@code test}. Không bao giờ bật trên môi trường production (NFR-PRI-04).
 */
@Slf4j
@Component
@Profile({"local", "dev", "test"})
@ConditionalOnProperty(name = "filmlink.mail.provider", havingValue = "log", matchIfMissing = true)
public class LoggingEmailClient implements EmailClient {

  @Override
  public void send(String recipient, String subject, String body) {
    log.info("[MAIL provider=log] To: {} | Subject: {}\n{}", recipient, subject, body);
  }

  @Override
  public void sendHtml(String recipient, String subject, String htmlBody) {
    log.info("[MAIL provider=log (HTML)] To: {} | Subject: {}\n{}", recipient, subject, htmlBody);
  }
}
