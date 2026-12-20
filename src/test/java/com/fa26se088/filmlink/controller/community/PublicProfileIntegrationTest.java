package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.controller.order.SqlStatementCounter;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** LI-01: trang cá nhân công khai và {@code accountId} trong các DTO tác giả. */
class PublicProfileIntegrationTest extends ModerationIntegrationTestBase {

  private static final String USERS = "/api/v1/public/users/";

  @Test
  @DisplayName("LI-01, NFR-PRI-04 stats chỉ đếm VISIBLE; response không có email, số điện thoại")
  void profile_statsAndPrivacy() throws Exception {
    jdbcTemplate.update(
        "UPDATE user_accounts SET phone_number = '0901234567' WHERE id = ?", photographer.getId());
    feedPost(photographer);
    feedPost(photographer);
    hide("photo_feed_posts", feedPost(photographer));
    thread(photographer);
    hide("forum_threads", thread(photographer));
    long visible = thread(owner);
    accept(visible, answer(photographer, visible));
    answer(photographer, visible);
    hide("forum_answers", answer(photographer, visible));
    long hidden = thread(owner);
    accept(hidden, answer(photographer, hidden));
    hide("forum_threads", hidden);

    String json =
        body(
            fetch(USERS + photographer.getId(), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(photographer.getId()))
                .andExpect(jsonPath("$.displayName").value("Lab Tester"))
                .andExpect(jsonPath("$.avatarUrl").value(nullValue()))
                .andExpect(jsonPath("$.role").value("PHOTOGRAPHER"))
                .andExpect(jsonPath("$.expert").value(false))
                .andExpect(jsonPath("$.memberSince").isNotEmpty())
                .andExpect(jsonPath("$.stats.feedPosts").value(2))
                .andExpect(jsonPath("$.stats.forumThreads").value(1))
                .andExpect(jsonPath("$.stats.forumAnswers").value(2))
                .andExpect(jsonPath("$.stats.acceptedAnswers").value(1)));
    assertThat(JsonPath.<Map<String, Object>>read(json, "$").keySet())
        .containsExactlyInAnyOrder(
            "accountId", "displayName", "avatarUrl", "role", "expert", "memberSince", "stats");
    assertThat(json).doesNotContain("@", "0901234567");
  }

  @Test
  @DisplayName("LI-01, BR-02 Expert có huy hiệu; Film Lab Owner có labId, labName")
  void profile_expertAndLabOwner() throws Exception {
    fetch(USERS + account(UserAccountRole.PHOTOGRAPHY_EXPERT).getId(), null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.expert").value(true));
    fetch(USERS + owner.getId(), null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.role").value("FILM_LAB_OWNER"))
        .andExpect(jsonPath("$.labId").value(labId))
        .andExpect(jsonPath("$.labName").value("Community Lab"));
  }

  @Test
  @DisplayName("LI-01 tài khoản không ACTIVE, ADMIN, MODERATOR, không tồn tại -> cùng một 404")
  void profile_notPublic() throws Exception {
    List<Long> ids = new ArrayList<>();
    ids.add(Long.MAX_VALUE);
    ids.add(moderator.getId());
    ids.add(account(UserAccountRole.ADMIN).getId());
    for (UserAccountStatus accountStatus : UserAccountStatus.values()) {
      if (accountStatus != UserAccountStatus.ACTIVE) {
        UserAccount account = account(UserAccountRole.PHOTOGRAPHER);
        jdbcTemplate.update(
            "UPDATE user_accounts SET status = ?, lock_reason = 'Vi phạm nội quy',"
                + " deleted_at = CASE WHEN ? IN ('DELETED', 'INACTIVE') THEN now() END WHERE id = ?",
            accountStatus.name(),
            accountStatus.name(),
            account.getId());
        ids.add(account.getId());
      }
    }
    for (Long id : ids) {
      for (String path : List.of("", "/feed/posts")) {
        fetch(USERS + id + path, null)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.errorCode").value("PUBLIC_PROFILE_NOT_FOUND"))
            .andExpect(jsonPath("$.detail").value("Không tìm thấy trang cá nhân."));
      }
    }
  }

  @Test
  @DisplayName("LI-01, UC50 đang bị khoá tạm -> 404 hồ sơ và bài feed; hết hạn hoặc gỡ khoá -> 200")
  void profile_suspended() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post).andExpect(status().isCreated());
    long action = idOf(decide(POST, post, "HIDE", "LOCK_7_DAYS").andExpect(status().isCreated()));
    expectProfile(404);

    jdbcTemplate.update(
        "UPDATE account_suspensions SET starts_at = now() - interval '8 days',"
            + " ends_at = now() - interval '1 day' WHERE user_account_id = ?",
        photographer.getId());
    expectProfile(200);

    jdbcTemplate.update(
        "UPDATE account_suspensions SET ends_at = now() + interval '1 day'"
            + " WHERE user_account_id = ?",
        photographer.getId());
    expectProfile(404);
    restore(action, REASON).andExpect(status().isCreated());
    expectProfile(200);
  }

  private void expectProfile(int httpStatus) throws Exception {
    for (String path : List.of("", "/feed/posts")) {
      String json =
          body(
              fetch(USERS + photographer.getId() + path, null)
                  .andExpect(status().is(httpStatus)));
      assertThat(json.contains("PUBLIC_PROFILE_NOT_FOUND")).isEqualTo(httpStatus == 404);
    }
  }

  @Test
  @DisplayName("LI-01, UC39 bài feed của một người: chỉ VISIBLE, mới nhất trước, không N+1")
  void profile_feedPosts() throws Exception {
    long first = feedPost(photographer);
    long second = feedPost(photographer);
    hide("photo_feed_posts", feedPost(photographer));
    feedPost(owner);
    String path = USERS + photographer.getId() + "/feed/posts";

    assertThat(ids(fetch(path, null))).containsExactly(second, first);
    fetch(path, photographer)
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].editable").value(true));

    for (int i = 0; i < 20; i++) {
      feedPost(photographer);
    }
    assertThat(SqlStatementCounter.count(() -> fetch(path + "?size=20", null)))
        .isEqualTo(SqlStatementCounter.count(() -> fetch(path + "?size=1", null)));
  }

  @Test
  @DisplayName("LI-01 tác giả bài feed, bình luận, đánh giá, bài Expert đều có accountId")
  void authors_haveAccountId() throws Exception {
    long post = feedPost(photographer);
    comment(reporter, post);
    review(photographer, 5);
    UserAccount expert = account(UserAccountRole.PHOTOGRAPHY_EXPERT);
    long article =
        jdbcTemplate.queryForObject(
            "INSERT INTO expert_articles (author_account_id, title, category, content)"
                + " VALUES (?, 'Bài viết mẫu của Expert', 'TUTORIAL', ?) RETURNING id",
            Long.class,
            expert.getId(),
            "a".repeat(100));
    try {
      fetch("/api/v1/public/feed/posts/" + post, null)
          .andExpect(jsonPath("$.author.accountId").value(photographer.getId()));
      fetch("/api/v1/public/feed/posts/" + post + "/comments", null)
          .andExpect(jsonPath("$.content[0].author.accountId").value(reporter.getId()));
      fetch("/api/v1/public/film-labs/" + labId + "/reviews", null)
          .andExpect(jsonPath("$.content[0].author.accountId").value(photographer.getId()));
      fetch("/api/v1/public/expert-articles/" + article, null)
          .andExpect(jsonPath("$.author.accountId").value(expert.getId()));
    } finally {
      jdbcTemplate.update("DELETE FROM expert_articles WHERE id = ?", article);
    }
  }

  // ---------------------------------------------------------------- dữ liệu

  private long thread(UserAccount author) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO forum_threads (author_account_id, title, content)"
            + " VALUES (?, 'Thread mẫu của hồ sơ', 'Nội dung') RETURNING id",
        Long.class,
        author.getId());
  }

  private long answer(UserAccount author, long threadId) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO forum_answers (forum_thread_id, author_account_id, content)"
            + " VALUES (?, ?, 'Câu trả lời') RETURNING id",
        Long.class,
        threadId,
        author.getId());
  }

  private void accept(long threadId, long answerId) {
    jdbcTemplate.update(
        "UPDATE forum_threads SET accepted_answer_id = ? WHERE id = ?", answerId, threadId);
  }

  private void hide(String table, long id) {
    jdbcTemplate.update("UPDATE " + table + " SET status = 'HIDDEN' WHERE id = ?", id);
  }
}
