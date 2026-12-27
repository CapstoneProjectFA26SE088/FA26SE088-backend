package com.fa26se088.filmlink.service.notification.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse;
import com.fa26se088.filmlink.entity.notification.Notification;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.mapper.notification.NotificationMapper;
import com.fa26se088.filmlink.repository.notification.NotificationRepository;
import com.fa26se088.filmlink.service.notification.event.NotificationChannel;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.notification.event.UnreadMerge;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NotificationServiceImplTest {

  private static final Long ACCOUNT_ID = 100L;
  private static final String EMAIL = "user@filmlink.test";
  private static final String FULL_NAME = "Nguyen Van B";

  @Mock private UserAccountService userAccountService;
  @Mock private EmailClient emailClient;
  @Mock private NotificationRepository notificationRepository;

  private NotificationServiceImpl notificationService;

  @BeforeEach
  void setUp() {
    notificationService =
        new NotificationServiceImpl(
            userAccountService,
            emailClient,
            notificationRepository,
            new NotificationMapper(),
            Clock.systemUTC());
  }

  @Test
  void notify_whenEmailNotificationEnabled_sendsEmailWithFormattedContent() {
    // Giả lập tài khoản ACTIVE và bật nhận email (is_email_notification_enabled = true)
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, true, true, true, true)));

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.ORDER_STATUS,
        "Đơn hàng đã được nhận",
        "Cuộn phim của bạn đã đến Lab và đang chờ xếp lịch tráng.",
        "https://filmlink.vn/orders/SO-1024");

    ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

    verify(emailClient).send(eq(EMAIL), subjectCaptor.capture(), bodyCaptor.capture());

    assertThat(subjectCaptor.getValue()).isEqualTo("FilmLink - Đơn hàng đã được nhận");
    String emailBody = bodyCaptor.getValue();
    assertThat(emailBody).contains("Xin chào " + FULL_NAME);
    assertThat(emailBody).contains("Cuộn phim của bạn đã đến Lab và đang chờ xếp lịch tráng.");
    assertThat(emailBody).contains("Xem chi tiết tại: https://filmlink.vn/orders/SO-1024");
    assertThat(emailBody).contains("Đội ngũ FilmLink");
  }

  @Test
  void notify_whenEmailNotificationDisabled_doesNotSendEmail() {
    // Giả lập tài khoản tắt nhận thông báo qua email (is_email_notification_enabled = false)
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, false, true, true, true)));

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.MARKETPLACE,
        "Có người mua thiết bị ký gửi",
        "Tin đăng Body máy ảnh Leica của bạn đã được thanh toán.",
        null);

    // Tôn trọng is_email_notification_enabled: không gọi EmailClient
    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void notify_securityType_sendsEmailEvenWhenEmailNotificationDisabled() {
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, false, true, true, true)));

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.SECURITY,
        "Cảnh báo bảo mật: Mật khẩu đã được thay đổi",
        "Mật khẩu tài khoản FilmLink của bạn vừa được thay đổi.",
        null);

    verify(emailClient).send(eq(EMAIL), anyString(), anyString());
  }

  @Test
  void notify_whenAccountNotFound_doesNotSendEmail() {
    when(userAccountService.getNotificationPreference(ACCOUNT_ID)).thenReturn(Optional.empty());

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.SYSTEM,
        "Bảo trì hệ thống",
        "Hệ thống sẽ bảo trì lúc 02:00.",
        null);

    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void notify_whenAccountInactive_doesNotSendEmail() {
    // Tài khoản bị khoá hoặc chưa verify (active = false)
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, true, true, true, false)));

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.SYSTEM,
        "Thông báo",
        "Nội dung thông báo",
        null);

    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void notify_whenAccountIdNull_doesNotSendEmail() {
    notificationService.notify(
        null,
        NotificationType.SECURITY,
        "Cảnh báo",
        "Nội dung",
        null);

    verify(userAccountService, never()).getNotificationPreference(null);
    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void notify_whenSubjectAlreadyHasBrand_doesNotDuplicateBrand() {
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, true, true, true, true)));

    notificationService.notify(
        ACCOUNT_ID,
        NotificationType.SECURITY,
        "FilmLink - Cảnh báo bảo mật",
        "Mật khẩu đã đổi",
        null);

    verify(emailClient).send(eq(EMAIL), eq("FilmLink - Cảnh báo bảo mật"), anyString());
  }

  @Test
  @DisplayName("UC04 tắt thông báo trong app: notify vẫn gửi email nhưng không lưu dòng nào")
  void notify_whenInAppDisabled_onlySendsEmail() {
    preference(false);

    notificationService.notify(ACCOUNT_ID, NotificationType.ORDER_STATUS, "Tiêu đề", "Nội dung", null);

    verify(emailClient).send(eq(EMAIL), anyString(), anyString());
    verifyNoInteractions(notificationRepository);
  }

  @Test
  @DisplayName("UC04 notifyInApp lưu một dòng, không gửi email dù người nhận bật email")
  void notifyInApp_savesWithoutEmail() {
    preference(true);

    notificationService.notifyInApp(inApp(null));

    Notification saved = savedNotification();
    assertThat(saved.getContent()).isEqualTo("Nội dung");
    assertThat(saved.getLinkPath()).isEqualTo("/community/posts/1");
    assertThat(saved.getTargetType()).isNull();
    verifyNoInteractions(emailClient);
  }

  @Test
  @DisplayName("UC04 tắt thông báo trong app: notifyInApp không lưu và không gộp")
  void notifyInApp_whenInAppDisabled_doesNothing() {
    preference(false);

    notificationService.notifyInApp(inApp(new UnreadMerge("LIKE", 1L, "Gộp")));

    verifyNoInteractions(notificationRepository, emailClient);
  }

  @Test
  @DisplayName("UC04 còn thông báo chưa đọc cùng nhóm: đổi nội dung dòng đó, không thêm dòng")
  void notifyInApp_mergesIntoUnread() {
    preference(true);
    when(notificationRepository.updateUnreadContent(
            eq(ACCOUNT_ID), eq("LIKE"), eq(1L), eq("Gộp"), any()))
        .thenReturn(1);

    notificationService.notifyInApp(inApp(new UnreadMerge("LIKE", 1L, "Gộp")));

    verify(notificationRepository, never()).saveAndFlush(any());
  }

  @Test
  @DisplayName("UC04 không còn thông báo chưa đọc cùng nhóm: thêm dòng mới, ghi nhóm để lần sau gộp")
  void notifyInApp_withoutUnread_savesMergeTarget() {
    preference(true);

    notificationService.notifyInApp(inApp(new UnreadMerge("LIKE", 1L, "Gộp")));

    Notification saved = savedNotification();
    assertThat(saved.getContent()).isEqualTo("Nội dung");
    assertThat(saved.getTargetType()).isEqualTo("LIKE");
    assertThat(saved.getTargetId()).isEqualTo(1L);
  }

  private void preference(boolean inAppEnabled) {
    when(userAccountService.getNotificationPreference(ACCOUNT_ID))
        .thenReturn(
            Optional.of(
                new AccountNotificationPreferenceResponse(
                    ACCOUNT_ID, EMAIL, FULL_NAME, true, inAppEnabled, true, true)));
  }

  private static NotificationEvent inApp(UnreadMerge merge) {
    return new NotificationEvent(
        ACCOUNT_ID,
        NotificationType.COMMUNITY,
        "Tiêu đề",
        "Nội dung",
        "/community/posts/1",
        NotificationChannel.IN_APP_ONLY,
        merge);
  }

  private Notification savedNotification() {
    ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
    verify(notificationRepository).saveAndFlush(saved.capture());
    return saved.getValue();
  }
}
