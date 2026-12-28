package com.fa26se088.filmlink.service.notification.impl;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.notification.event.UnreadMerge;
import com.fa26se088.filmlink.dto.notification.response.NotificationResponse;
import com.fa26se088.filmlink.entity.notification.Notification;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.notification.NotificationMapper;
import com.fa26se088.filmlink.repository.notification.NotificationRepository;
import java.time.Clock;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Hiện thực {@link NotificationService} cho UC04: lưu thông báo trong app và gửi email.
 *
 * <p>Quy tắc và ranh giới kiến trúc:
 * <ul>
 *   <li><b>R4:</b> Không inject trực tiếp {@code UserAccountRepository} của domain account, mà gọi
 *       thông qua {@link UserAccountService#getNotificationPreference(Long)}.
 *   <li><b>R9:</b> Gửi email thông qua abstraction {@link EmailClient} (ở môi trường local dùng
 *       {@code LoggingEmailClient} ghi log, môi trường production dùng SMTP).
 *   <li><b>User Preference:</b> Tôn trọng {@code is_in_app_notification_enabled} và {@code
 *       is_email_notification_enabled}: người dùng tắt kênh nào thì bỏ qua kênh đó, trừ email cảnh
 *       báo bảo mật luôn gửi.
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

  private final UserAccountService userAccountService;
  private final EmailClient emailClient;
  private final NotificationRepository notificationRepository;
  private final NotificationMapper notificationMapper;
  private final Clock clock;

  private static final int MAX_TITLE_LENGTH = 150;
  private static final int MAX_CONTENT_LENGTH = 500;

  /**
   * UC04: Gửi thông báo đến người dùng trong app và qua email.
   *
   * <ul>
   *   <li>Lấy thông tin tài khoản và cấu hình thông báo từ {@link UserAccountService}.
   *   <li>Nếu tài khoản không tồn tại: ghi log cảnh báo và bỏ qua.
   *   <li>Lưu thông báo trong app, trừ khi người dùng đã tắt {@code is_in_app_notification_enabled}.
   *   <li>Tài khoản không còn hoạt động thì không gửi email.
   *   <li>Kiểm tra cờ {@code is_email_notification_enabled}: nếu tắt ({@code false}), ghi log và
   *       không gửi email.
   *   <li>Định dạng nội dung email (tiêu đề, lời chào, nội dung thông báo, liên kết hành động và
   *       chữ ký FilmLink).
   *   <li>Gửi thông qua {@link EmailClient}.
   * </ul>
   */
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void notify(Long accountId, NotificationType type, String title, String body, String link) {
    if (accountId == null) {
      log.warn("[Notification] Không thể gửi thông báo: accountId bị null. Type={}, Title={}", type, title);
      return;
    }

    // 1. Lấy thông tin cấu hình người nhận từ domain account (tuân thủ quy tắc R4)
    Optional<AccountNotificationPreferenceResponse> preferenceOpt =
        userAccountService.getNotificationPreference(accountId);

    if (preferenceOpt.isEmpty()) {
      log.warn(
          "[Notification] Không tìm thấy thông tin tài khoản accountId={} để gửi thông báo. Type={}, Title={}",
          accountId,
          type,
          title);
      return;
    }

    AccountNotificationPreferenceResponse preference = preferenceOpt.get();

    if (preference.inAppNotificationEnabled()) {
      saveInApp(accountId, type, title, body, link, null);
    }

    // Kiểm tra trạng thái hoạt động của tài khoản
    if (!preference.active()) {
      log.info(
          "[Notification] Bỏ qua gửi thông báo tới accountId={} do tài khoản không ở trạng thái ACTIVE.",
          accountId);
      return;
    }

    // 2. Tôn trọng cờ is_email_notification_enabled, trừ cảnh báo bảo mật (SECURITY) luôn gửi
    if (type != NotificationType.SECURITY && !preference.emailNotificationEnabled()) {
      log.info(
          "[Notification] Bỏ qua gửi email tới accountId={} ({}) do người dùng đã tắt tuỳ chọn nhận thông báo qua email (is_email_notification_enabled = false). Type={}, Title={}",
          accountId,
          preference.email(),
          type,
          title);
      return;
    }

    // 3. Xây dựng nội dung email hoàn chỉnh
    String emailSubject = formatSubject(title);
    String emailBody = formatEmailBody(preference.fullName(), body, link);

    // 4. Gửi qua EmailClient (local = log qua LoggingEmailClient, production = SMTP thật)
    log.info(
        "[Notification] Đang gửi email thông báo [{}] tới accountId={} ({})",
        type,
        accountId,
        preference.email());
    try {
      emailClient.send(preference.email(), emailSubject, emailBody);
    } catch (RuntimeException ex) {
      log.warn(
          "[Notification] Gửi email thất bại cho accountId={}; thông báo trong app vẫn được giữ.",
          accountId,
          ex);
    }
  }

  @Override
  @Transactional
  public void notifyInApp(NotificationEvent event) {
    boolean enabled =
        userAccountService
            .getNotificationPreference(event.accountId())
            .filter(AccountNotificationPreferenceResponse::inAppNotificationEnabled)
            .isPresent();
    if (!enabled || mergedIntoUnread(event)) {
      return;
    }
    saveInApp(
        event.accountId(),
        event.type(),
        event.title(),
        event.body(),
        event.link(),
        event.unreadMerge());
  }

  private boolean mergedIntoUnread(NotificationEvent event) {
    UnreadMerge merge = event.unreadMerge();
    return merge != null
        && notificationRepository.updateUnreadContent(
                event.accountId(),
                merge.targetType(),
                merge.targetId(),
                fit(merge.body(), MAX_CONTENT_LENGTH),
                clock.instant())
            > 0;
  }

  @Override
  @Transactional(readOnly = true)
  public Page<NotificationResponse> list(Long accountId, boolean unreadOnly, Pageable pageable) {
    Pageable sorted =
        PageRequest.of(
            pageable.getPageNumber(),
            pageable.getPageSize(),
            Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    Page<Notification> page =
        unreadOnly
            ? notificationRepository.findByUserAccountIdAndReadFalse(accountId, sorted)
            : notificationRepository.findByUserAccountId(accountId, sorted);
    return page.map(notificationMapper::toResponse);
  }

  @Override
  @Transactional(readOnly = true)
  public long unreadCount(Long accountId) {
    return notificationRepository.countByUserAccountIdAndReadFalse(accountId);
  }

  @Override
  @Transactional
  public NotificationResponse markRead(Long notificationId, Long accountId) {
    Notification notification =
        notificationRepository
            .findByIdAndUserAccountId(notificationId, accountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.NOTIFICATION_NOT_FOUND, "Không tìm thấy thông báo."));
    if (!notification.isRead()) {
      notification.setRead(true);
      notification.setReadAt(clock.instant());
    }
    return notificationMapper.toResponse(notification);
  }

  @Override
  @Transactional
  public int markAllRead(Long accountId) {
    return notificationRepository.markAllRead(accountId, clock.instant());
  }

  private void saveInApp(
      Long accountId,
      NotificationType type,
      String title,
      String body,
      String link,
      UnreadMerge merge) {
    Notification notification = new Notification();
    notification.setUserAccountId(accountId);
    notification.setNotificationType(type);
    notification.setTitle(fit(title, MAX_TITLE_LENGTH));
    notification.setContent(fit(body, MAX_CONTENT_LENGTH));
    notification.setLinkPath(link == null || link.isBlank() ? null : truncate(link.strip(), 500));
    if (merge != null) {
      notification.setTargetType(merge.targetType());
      notification.setTargetId(merge.targetId());
    }
    notificationRepository.saveAndFlush(notification);
  }

  private static String fit(String value, int max) {
    return truncate(value == null ? "" : value.strip(), max);
  }

  private static String truncate(String value, int max) {
    return value.length() <= max ? value : value.substring(0, max);
  }

  /**
   * Định dạng tiêu đề email có nhận diện thương hiệu FilmLink.
   */
  private String formatSubject(String title) {
    if (title == null || title.isBlank()) {
      return "FilmLink - Thông báo mới";
    }
    String stripped = title.strip();
    return stripped.startsWith("FilmLink") ? stripped : "FilmLink - " + stripped;
  }

  /**
   * Định dạng phần thân email chuyên nghiệp gồm lời chào, nội dung, đường dẫn và footer.
   */
  private String formatEmailBody(String recipientName, String body, String link) {
    StringBuilder builder = new StringBuilder();

    if (recipientName != null && !recipientName.isBlank()) {
      builder.append("Xin chào ").append(recipientName.strip()).append(",\n\n");
    } else {
      builder.append("Xin chào bạn,\n\n");
    }

    if (body != null && !body.isBlank()) {
      builder.append(body.strip()).append("\n\n");
    }

    if (link != null && !link.isBlank()) {
      builder.append("Xem chi tiết tại: ").append(link.strip()).append("\n\n");
    }

    builder.append("---\n")
        .append("Trân trọng,\n")
        .append("Đội ngũ FilmLink\n")
        .append("Đây là email tự động từ hệ thống FilmLink, vui lòng không trả lời trực tiếp email này.");

    return builder.toString();
  }
}
