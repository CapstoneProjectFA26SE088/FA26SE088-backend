package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** UC11, BR-36, UC39: bài feed của tài khoản bị Admin khoá tự ẩn, mở khoá thì tự hiện lại. */
class LockedAuthorFeedIntegrationTest extends ModerationIntegrationTestBase {

  private static final String POSTS = "/api/v1/feed/posts/";
  private static final String PUBLIC_POSTS = "/api/v1/public/feed/posts";

  private UserAccount admin;

  @BeforeEach
  void setUpAdmin() {
    admin = account(UserAccountRole.ADMIN);
  }

  /** Tài khoản bị khoá giữ FK tới Admin đã khoá; gỡ ra để lớp cha dọn được. */
  @AfterEach
  void releaseLocks() {
    jdbcTemplate.update(
        "UPDATE user_accounts SET locked_by_account_id = NULL WHERE locked_by_account_id = ?",
        admin.getId());
  }

  @Test
  @DisplayName("UC11, BR-36 Admin khoá → bài hết ở feed, trang lab, chi tiết 404; mở khoá → hiện lại")
  void lock_hidesPosts_unlockShowsThem() throws Exception {
    long userPost = postAtLab(photographer);
    long labPost = postAtLab(owner);
    comment(owner, userPost);
    assertPublic(List.of(labPost, userPost), List.of(labPost));

    lock(photographer);
    assertPublic(List.of(labPost), List.of(labPost));
    assertHidden(userPost);

    lock(owner);
    assertPublic(List.of(), List.of());
    assertHidden(labPost);

    unlock(photographer);
    unlock(owner);
    assertPublic(List.of(labPost, userPost), List.of(labPost));
    for (long postId : List.of(userPost, labPost)) {
      fetch(PUBLIC_POSTS + "/" + postId, null).andExpect(status().isOk());
      fetch(PUBLIC_POSTS + "/" + postId + "/comments", null).andExpect(status().isOk());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"LOCKED", "INACTIVE", "DELETED"})
  @DisplayName("BR-36 tác giả không còn ACTIVE: bài 404; thích, bỏ thích, bình luận, sửa bình luận → 409")
  void inactiveAuthor_postIsClosed(String accountStatus) throws Exception {
    long postId = postAtLab(photographer);
    long commentId = comment(reporter, postId);
    setStatus(photographer, accountStatus);

    assertPublic(List.of(), List.of());
    assertHidden(postId);
    assertRefused(put(POSTS + postId + "/like"), null);
    assertRefused(delete(POSTS + postId + "/like"), null);
    assertRefused(post(POSTS + postId + "/comments"), "Đẹp quá");
    assertRefused(put("/api/v1/feed/comments/" + commentId), "Sửa");
    assertThat(communityNotifications(photographer)).isZero();
  }

  @Test
  @DisplayName("BR-36 người bình luận bị khoá: bình luận cũ và tên vẫn còn, accountId null tới khi mở khoá")
  void lockedCommenter_commentStays() throws Exception {
    long postId = feedPost(photographer);
    long commentId = comment(reporter, postId);
    long other = comment(owner, postId);

    lock(reporter);
    assertThat(ids(comments(postId))).containsExactly(commentId, other);
    comments(postId)
        .andExpect(jsonPath("$.content[0].content").value("Bình luận mẫu"))
        .andExpect(jsonPath("$.content[0].author.displayName").value("Lab Tester"))
        .andExpect(jsonPath("$.content[0].author.accountId").value(nullValue()))
        .andExpect(jsonPath("$.content[1].author.accountId").value(owner.getId()));
    fetch(PUBLIC_POSTS + "/" + postId, null).andExpect(jsonPath("$.commentCount").value(2));

    unlock(reporter);
    comments(postId)
        .andExpect(jsonPath("$.content[0].author.accountId").value(reporter.getId()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"LOCK_7_DAYS", "LOCK_30_DAYS"})
  @DisplayName("UC50 Moderator khoá tạm tác giả: chỉ bài vi phạm bị ẩn, bài khác vẫn hiện")
  void suspendedAuthor_otherPostsStay(String sanction) throws Exception {
    long violating = postAtLab(photographer);
    long other = postAtLab(photographer);
    reportSpam(reporter, POST, violating).andExpect(status().isCreated());
    decide(POST, violating, "HIDE", sanction).andExpect(status().isCreated());

    assertPublic(List.of(other), List.of());
    fetch(PUBLIC_POSTS + "/" + other, null).andExpect(status().isOk());
    fetch(PUBLIC_POSTS + "/" + violating, null).andExpect(status().isNotFound());
    call(put(POSTS + other + "/like"), reporter).andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- tiện ích

  /** Bài gắn lab của test, để lọc feed theo lab mà không lẫn dữ liệu khác trong schema. */
  private long postAtLab(UserAccount author) {
    long postId = feedPost(author);
    jdbcTemplate.update("UPDATE photo_feed_posts SET film_lab_id = ? WHERE id = ?", labId, postId);
    return postId;
  }

  private void lock(UserAccount account) throws Exception {
    callJson(
            post("/api/v1/admin/accounts/" + account.getId() + "/lock"),
            admin,
            "{\"reason\": \"Vi phạm nội quy cộng đồng\", \"confirmOpenOrders\": false}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("LOCKED"));
  }

  private void unlock(UserAccount account) throws Exception {
    call(post("/api/v1/admin/accounts/" + account.getId() + "/unlock"), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));
  }

  private void setStatus(UserAccount account, String accountStatus) {
    jdbcTemplate.update(
        "UPDATE user_accounts SET status = ?, lock_reason = 'Vi phạm nội quy',"
            + " deleted_at = CASE WHEN ? IN ('DELETED', 'INACTIVE') THEN now() END WHERE id = ?",
        accountStatus,
        accountStatus,
        account.getId());
  }

  private ResultActions comments(long postId) throws Exception {
    return fetch(PUBLIC_POSTS + "/" + postId + "/comments", null);
  }

  /** Feed lọc theo lab và bài PR ở trang lab: đúng bài, đúng thứ tự, đúng tổng số. */
  private void assertPublic(List<Long> feed, List<Long> labPage) throws Exception {
    assertPage(PUBLIC_POSTS + "?filmLabId=" + labId, feed);
    assertPage("/api/v1/public/film-labs/" + labId + "/posts", labPage);
  }

  private void assertPage(String path, List<Long> expected) throws Exception {
    ResultActions page =
        fetch(path, null)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(expected.size()));
    assertThat(ids(page)).isEqualTo(expected);
  }

  /** Không mở được chi tiết và bình luận, nhưng {@code status} của bài vẫn giữ nguyên. */
  private void assertHidden(long postId) throws Exception {
    for (String path : List.of("", "/comments")) {
      fetch(PUBLIC_POSTS + "/" + postId + path, reporter)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM photo_feed_posts WHERE id = ?", String.class, postId))
        .isEqualTo("VISIBLE");
  }

  /** {@code content} null khi API không có body. */
  private void assertRefused(MockHttpServletRequestBuilder request, String content)
      throws Exception {
    ResultActions result =
        content == null
            ? call(request, reporter)
            : callJson(request, reporter, "{\"content\": \"" + content + "\"}");
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FEED_POST_NOT_VISIBLE"));
  }
}
