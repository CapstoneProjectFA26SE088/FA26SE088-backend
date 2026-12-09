package com.fa26se088.filmlink.controller.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.notification.Notification;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.notification.NotificationRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.notification.NotificationService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** P-01: thông báo trong app lưu DB và 4 API đọc. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationControllerIntegrationTest {

  private static final String PATH = "/api/v1/notifications";

  @Autowired private MockMvc mockMvc;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private NotificationRepository notificationRepository;
  @Autowired private NotificationService notificationService;
  @Autowired private JwtTokenProvider jwtTokenProvider;

  private final List<UserAccount> accounts = new ArrayList<>();

  @AfterEach
  void cleanUp() {
    for (UserAccount account : accounts) {
      notificationRepository.deleteAll(
          notificationRepository.findByUserAccountId(
              account.getId(), org.springframework.data.domain.Pageable.unpaged()));
    }
    userAccountRepository.deleteAll(accounts);
  }

  @Test
  @DisplayName("P-01 notify lưu một dòng kể cả khi tắt email")
  void notifySavesRowEvenWhenEmailDisabled() {
    UserAccount user = account(false);

    notificationService.notify(
        user.getId(), NotificationType.ORDER_STATUS, "Đơn đã được nhận", "Nội dung", "/orders/1");

    List<Notification> rows =
        notificationRepository
            .findByUserAccountId(user.getId(), org.springframework.data.domain.Pageable.unpaged())
            .getContent();
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).getNotificationType()).isEqualTo(NotificationType.ORDER_STATUS);
    assertThat(rows.get(0).getLinkPath()).isEqualTo("/orders/1");
    assertThat(rows.get(0).isRead()).isFalse();
  }

  @Test
  @DisplayName("P-01 lưu được loại ORDER_STATUS và SECURITY (kiểm migration)")
  void savesLegacyJavaTypes() {
    UserAccount user = account(true);

    notificationService.notify(user.getId(), NotificationType.SECURITY, "a", "b", null);
    notificationService.notify(user.getId(), NotificationType.ORDER_STATUS, "c", "d", null);

    assertThat(notificationRepository.countByUserAccountIdAndReadFalse(user.getId())).isEqualTo(2);
  }

  @Test
  @DisplayName("P-01 danh sách chỉ trả thông báo của chính mình, mới nhất trước")
  void listReturnsOwnNewestFirst() throws Exception {
    UserAccount me = account(true);
    UserAccount other = account(true);
    notificationService.notify(me.getId(), NotificationType.PAYMENT, "cũ", "x", null);
    notificationService.notify(me.getId(), NotificationType.PAYMENT, "mới", "x", null);
    notificationService.notify(other.getId(), NotificationType.PAYMENT, "của người khác", "x", null);

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].title").value("mới"))
        .andExpect(jsonPath("$.content[1].title").value("cũ"))
        .andExpect(jsonPath("$.content[0].read").value(false));
  }

  @Test
  @DisplayName("P-01 đánh dấu đã đọc và read-all cập nhật unread-count")
  void markReadAndReadAllUpdateUnreadCount() throws Exception {
    UserAccount me = account(true);
    for (int i = 0; i < 3; i++) {
      notificationService.notify(me.getId(), NotificationType.SYSTEM, "t" + i, "x", null);
    }
    Long firstId =
        notificationRepository
            .findByUserAccountId(me.getId(), org.springframework.data.domain.Pageable.unpaged())
            .getContent()
            .get(0)
            .getId();

    mockMvc
        .perform(get(PATH + "/unread-count").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(jsonPath("$.count").value(3));

    mockMvc
        .perform(patch(PATH + "/" + firstId + "/read").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.read").value(true));
    // Đọc lần hai không lỗi.
    mockMvc
        .perform(patch(PATH + "/" + firstId + "/read").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(PATH + "/unread-count").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(jsonPath("$.count").value(2));

    mockMvc
        .perform(patch(PATH + "/read-all").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updated").value(2));

    mockMvc
        .perform(get(PATH + "/unread-count").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(jsonPath("$.count").value(0));
  }

  @Test
  @DisplayName("P-01 đọc thông báo của người khác trả 404")
  void markReadOfOtherUserReturns404() throws Exception {
    UserAccount me = account(true);
    UserAccount other = account(true);
    notificationService.notify(other.getId(), NotificationType.SYSTEM, "t", "x", null);
    Long otherId =
        notificationRepository
            .findByUserAccountId(other.getId(), org.springframework.data.domain.Pageable.unpaged())
            .getContent()
            .get(0)
            .getId();

    mockMvc
        .perform(patch(PATH + "/" + otherId + "/read").header(HttpHeaders.AUTHORIZATION, bearer(me)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("NOTIFICATION_NOT_FOUND"));
  }

  @Test
  @DisplayName("P-01 chưa đăng nhập trả 401")
  void anonymousGets401() throws Exception {
    mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  private UserAccount account(boolean emailEnabled) {
    UserAccount account = new UserAccount();
    account.setEmail("notif-it-" + UUID.randomUUID() + "@example.com");
    account.setPasswordHash("not-a-real-hash");
    account.setFullName("Notification Tester");
    account.setRole(UserAccountRole.PHOTOGRAPHER);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailNotificationEnabled(emailEnabled);
    account.setTermsAcceptedAt(Instant.now());
    accounts.add(userAccountRepository.save(account));
    return account;
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
