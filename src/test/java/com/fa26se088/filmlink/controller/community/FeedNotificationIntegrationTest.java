package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

/** UC04, UC39: chủ bài nhận thông báo trong app khi có lượt thích, bình luận; không có email. */
class FeedNotificationIntegrationTest extends CommunityIntegrationTestBase {

  private static final String POSTS = "/api/v1/feed/posts";
  private static final String NOTIFICATIONS = "/api/v1/notifications";

  @MockitoBean private EmailClient emailClient;

  private UserAccount an;
  private UserAccount binh;
  private long postId;

  @BeforeEach
  void setUpPost() throws Exception {
    an = named("Nguyễn An");
    binh = named("Trần Bình");
    postId =
        idOf(
            callMultipart(HttpMethod.POST, POSTS, photographer, "{}", images("images", 1))
                .andExpect(status().isCreated()));
  }

  @Test
  @DisplayName("UC04 bình luận → chủ bài có đúng một thông báo dẫn tới phần bình luận, không email")
  void comment_notifiesPostAuthor() throws Exception {
    comment(an).andExpect(status().isCreated());

    fetch(NOTIFICATIONS, photographer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].type").value("COMMUNITY"))
        .andExpect(jsonPath("$.content[0].title").value("Bài viết của bạn có bình luận mới"))
        .andExpect(jsonPath("$.content[0].content").value("Nguyễn An đã bình luận bài viết của bạn."))
        .andExpect(
            jsonPath("$.content[0].linkPath").value("/community/posts/" + postId + "#comments"))
        .andExpect(jsonPath("$.content[0].read").value(false));
    assertThat(communityNotifications(an)).isZero();
    verifyNoInteractions(emailClient);
  }

  @Test
  @DisplayName("UC04 thích, bỏ thích, thích lại khi chưa đọc → vẫn một thông báo, không email")
  void like_repeated_keepsOneNotification() throws Exception {
    for (int i = 0; i < 3; i++) {
      like(an);
      like(an);
      call(delete(likePath()), an).andExpect(status().isOk());
    }
    like(an);

    fetch(NOTIFICATIONS, photographer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].title").value("Bài viết của bạn có lượt thích mới"))
        .andExpect(jsonPath("$.content[0].content").value("Nguyễn An đã thích bài viết của bạn."))
        .andExpect(jsonPath("$.content[0].linkPath").value("/community/posts/" + postId));
    verifyNoInteractions(emailClient);
  }

  @Test
  @DisplayName("UC04 người khác thích tiếp khi chưa đọc → gộp, không đếm lượt chủ bài tự thích")
  void like_byOthers_isMergedWhileUnread() throws Exception {
    like(photographer);
    like(owner);
    like(an);
    like(binh);

    fetch(NOTIFICATIONS, photographer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(
            jsonPath("$.content[0].content")
                .value("Trần Bình và 2 người khác đã thích bài viết của bạn."));
  }

  @Test
  @DisplayName("UC04 đã đọc rồi mới có lượt thích → thông báo mới; bình luận không bị gộp chung")
  void like_afterRead_addsNotification() throws Exception {
    like(an);
    comment(an).andExpect(status().isCreated());
    call(patch(NOTIFICATIONS + "/read-all"), photographer)
        .andExpect(jsonPath("$.updated").value(2));
    like(binh);

    fetch(NOTIFICATIONS + "?unreadOnly=true", photographer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].content").value("Trần Bình đã thích bài viết của bạn."));
    assertThat(communityNotifications(photographer)).isEqualTo(3);
  }

  @Test
  @DisplayName("UC04 tự thích, tự bình luận bài của mình → không thông báo")
  void ownInteraction_isNotNotified() throws Exception {
    like(photographer);
    comment(photographer).andExpect(status().isCreated());

    assertThat(communityNotifications(photographer)).isZero();
  }

  @Test
  @DisplayName("UC04 chủ bài đã tắt thông báo trong app → không nhận; bật lại thì nhận")
  void inAppDisabled_receivesNothing() throws Exception {
    setInApp(false);
    like(an);
    comment(an).andExpect(status().isCreated());
    assertThat(communityNotifications(photographer)).isZero();

    setInApp(true);
    comment(an).andExpect(status().isCreated());
    assertThat(communityNotifications(photographer)).isEqualTo(1);
  }

  @Test
  @DisplayName("UC04 nhiều người thích cùng lúc → một thông báo, đếm đủ người, không cạn kết nối DB")
  void like_concurrently_keepsOneNotification() throws Exception {
    List<UserAccount> likers = List.of(an, binh, owner, named("Lê Chi"));
    CyclicBarrier barrier = new CyclicBarrier(likers.size());
    try (ExecutorService executor = Executors.newFixedThreadPool(likers.size())) {
      List<Future<?>> calls = new ArrayList<>();
      for (UserAccount liker : likers) {
        calls.add(
            executor.submit(
                () -> {
                  barrier.await(10, TimeUnit.SECONDS);
                  like(liker);
                  return null;
                }));
      }
      for (Future<?> call : calls) {
        call.get(30, TimeUnit.SECONDS);
      }
    }

    fetch(NOTIFICATIONS, photographer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(
            jsonPath("$.content[0].content")
                .value(endsWith(" và 3 người khác đã thích bài viết của bạn.")));
  }

  // ---------------------------------------------------------------- tiện ích

  private UserAccount named(String fullName) {
    UserAccount account = account(UserAccountRole.PHOTOGRAPHER);
    jdbcTemplate.update(
        "UPDATE user_accounts SET full_name = ? WHERE id = ?", fullName, account.getId());
    return account;
  }

  /** Bật tắt bằng đúng API mà trang tài khoản dùng. */
  private void setInApp(boolean enabled) throws Exception {
    callJson(
            put("/api/v1/accounts/me"),
            photographer,
            "{\"fullName\":\"Chủ bài\",\"inAppNotificationEnabled\":" + enabled + "}")
        .andExpect(status().isOk());
  }

  private String likePath() {
    return POSTS + "/" + postId + "/like";
  }

  private void like(UserAccount caller) throws Exception {
    call(put(likePath()), caller).andExpect(status().isOk());
  }

  private ResultActions comment(UserAccount caller) throws Exception {
    return callJson(
        post(POSTS + "/" + postId + "/comments"), caller, "{\"content\":\"Đẹp quá\"}");
  }
}
