package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.moderation.ModerationActionRepository;
import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;

/** UC50 trên DB thật: quyết định, hình phạt, hoàn tác và bác hàng loạt. */
class ContentModerationIntegrationTest extends ModerationIntegrationTestBase {

  private static final String PASSWORD = "Matkhau123";

  @Autowired private PasswordEncoder passwordEncoder;

  // ---------------------------------------------------------------- quyết định

  @Test
  @DisplayName("UC50 HIDE bài feed: rời feed, báo cáo ACTIONED, báo tác giả, người báo cáo; audit")
  void hide_post() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    reportSpam(owner, POST, post);

    decide(POST, post, "HIDE", "NONE")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.decision").value("HIDE"))
        .andExpect(jsonPath("$.reason").value(REASON))
        .andExpect(jsonPath("$.requestedSanction").value("NONE"))
        .andExpect(jsonPath("$.appliedSanction").value("NONE"))
        .andExpect(jsonPath("$.escalated").value(false))
        .andExpect(jsonPath("$.suspensionEndsAt").value(nullValue()))
        .andExpect(jsonPath("$.resolvedReportCount").value(2))
        .andExpect(jsonPath("$.moderator.accountId").value(moderator.getId()));

    fetch("/api/v1/public/feed/posts/" + post, null).andExpect(status().isNotFound());
    assertThat(ids(fetch("/api/v1/public/feed/posts?size=100", null))).doesNotContain(post);
    assertThat(reportStatus(reporter, POST, post)).isEqualTo("ACTIONED");
    assertThat(reportStatus(owner, POST, post)).isEqualTo("ACTIONED");
    assertThat(moderationNotifications(photographer)).isEqualTo(1);
    assertThat(moderationNotifications(reporter)).isEqualTo(1);
    assertThat(notificationText(photographer)).contains(REASON);
    assertThat(notificationText(reporter)).doesNotContain(REASON);
    assertAudited("MODERATION_CONTENT_HIDDEN", POST, post, 1);
  }

  @Test
  @DisplayName("UC50 REMOVE đánh giá -> điểm trung bình của lab tính lại không còn đánh giá đó")
  void remove_reviewRecalculatesRating() throws Exception {
    review(photographer, 5);
    long bad = review(photographer, 1);
    String summary = "/api/v1/public/film-labs/" + labId + "/reviews/summary";
    fetch(summary, null).andExpect(jsonPath("$.averageRating").value(3.0));
    reportSpam(owner, REVIEW, bad);

    decide(REVIEW, bad, "REMOVE", "NONE").andExpect(status().isCreated());

    fetch(summary, null)
        .andExpect(jsonPath("$.averageRating").value(5.0))
        .andExpect(jsonPath("$.reviewCount").value(1));
    assertAudited("MODERATION_CONTENT_REMOVED", REVIEW, bad, 1);
  }

  @Test
  @DisplayName("UC50 KEEP bình luận: báo cáo DISMISSED, nội dung giữ nguyên, không cần lý do")
  void keep_comment() throws Exception {
    long post = feedPost(owner);
    long comment = comment(photographer, post);
    reportSpam(reporter, COMMENT, comment);

    decide(COMMENT, comment, "KEEP", "NONE", null, revision(COMMENT, comment))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reason").value(nullValue()));

    assertThat(reportStatus(reporter, COMMENT, comment)).isEqualTo("DISMISSED");
    assertThat(ids(fetch("/api/v1/public/feed/posts/" + post + "/comments", null)))
        .containsExactly(comment);
    assertThat(moderationNotifications(reporter)).isEqualTo(1);
    assertAudited("MODERATION_CONTENT_KEPT", COMMENT, comment, 1);
  }

  @Test
  @DisplayName("UC50 HIDE / REMOVE thiếu hoặc ngắn lý do, KEEP kèm hình phạt, RESTORE -> 400")
  void decide_invalidRequest() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    String revision = revision(POST, post);
    for (String decision : List.of("HIDE", "REMOVE")) {
      for (String reason : new String[] {null, "", "ngắn", "ngắn          "}) {
        decide(POST, post, decision, "NONE", reason, revision)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("reason"));
      }
    }
    decide(POST, post, "HIDE", "NONE", "a".repeat(501), revision)
        .andExpect(status().isBadRequest());
    expectError(
        decide(POST, post, "KEEP", "WARNING"), 400, "MODERATION_SANCTION_NOT_ALLOWED");
    decide(POST, post, "RESTORE", "NONE")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("decision"));
    decide(POST, post, "HIDE", "NONE", REASON, "")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("contentRevision"));
    assertThat(reportStatus(reporter, POST, post)).isEqualTo("OPEN");
    assertThat(actionCount(POST, post)).isZero();
  }

  @Test
  @DisplayName("UC50 tác giả sửa bài sau khi Moderator mở -> 409 CONTENT_CHANGED, tải lại thì được")
  void decide_staleRevision() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    String stale = revision(POST, post);
    callJson(
            put("/api/v1/feed/posts/" + post), photographer, "{\"caption\": \"Caption đã sửa\"}")
        .andExpect(status().isOk());

    expectError(
        decide(POST, post, "HIDE", "NONE", REASON, stale), 409, "MODERATION_CONTENT_CHANGED");
    assertThat(actionCount(POST, post)).isZero();
    decide(POST, post, "HIDE", "NONE").andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC50 hết báo cáo OPEN -> 409; REMOVE nội dung đang HIDDEN không cần báo cáo mới")
  void decide_withoutOpenReport() throws Exception {
    long post = feedPost(photographer);
    expectError(decide(POST, post, "REMOVE", "NONE"), 409, "MODERATION_NO_OPEN_REPORT");
    reportSpam(reporter, POST, post);
    decide(POST, post, "HIDE", "NONE").andExpect(status().isCreated());

    expectError(decide(POST, post, "HIDE", "NONE"), 409, "MODERATION_NO_OPEN_REPORT");
    expectError(decide(POST, post, "KEEP", "NONE"), 409, "MODERATION_NO_OPEN_REPORT");
    decide(POST, post, "REMOVE", "NONE")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.resolvedReportCount").value(0));
    assertThat(postStatus(post)).isEqualTo("REMOVED");
    expectError(decide(POST, post, "REMOVE", "NONE"), 409, "MODERATION_NO_OPEN_REPORT");
  }

  @Test
  @DisplayName("UC50 tác giả đã tự gỡ: HIDE, REMOVE -> 409 DECISION_INVALID; KEEP vẫn được")
  void decide_afterAuthorRemoved() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    call(delete("/api/v1/feed/posts/" + post), photographer).andExpect(status().isNoContent());

    expectError(decide(POST, post, "HIDE", "NONE"), 409, "MODERATION_DECISION_INVALID");
    expectError(decide(POST, post, "REMOVE", "NONE"), 409, "MODERATION_DECISION_INVALID");
    decide(POST, post, "KEEP", "NONE").andExpect(status().isCreated());
    assertThat(postStatus(post)).isEqualTo("REMOVED");
  }

  @Test
  @DisplayName("UC50 hai Moderator quyết định cùng lúc -> đúng một quyết định, người sau 409")
  void decide_concurrently() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    String revision = revision(POST, post);

    List<Integer> statuses =
        together(
            () -> statusOf(decide(POST, post, "HIDE", "WARNING", REASON, revision)),
            () -> statusOf(decide(POST, post, "REMOVE", "WARNING", REASON, revision)));

    assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    assertThat(actionCount(POST, post)).isEqualTo(1);
  }

  // ---------------------------------------------------------------- hình phạt

  @Test
  @DisplayName("UH-30 WARNING lần một -> WARNING, lần hai -> LOCK_7_DAYS, lần ba -> LOCK_30_DAYS")
  void warning_escalates() throws Exception {
    long first = reportedPost();
    detail(moderator, POST, first)
        .andExpect(jsonPath("$.author.suggestedSanction").value("WARNING"));
    decide(POST, first, "HIDE", "WARNING")
        .andExpect(jsonPath("$.appliedSanction").value("WARNING"))
        .andExpect(jsonPath("$.escalated").value(false));

    long second = reportedPost();
    detail(moderator, POST, second)
        .andExpect(jsonPath("$.author.sanctionsLast90Days.warnings").value(1))
        .andExpect(jsonPath("$.author.suggestedSanction").value("LOCK_7_DAYS"));
    ResultActions locked =
        decide(POST, second, "HIDE", "WARNING")
            .andExpect(jsonPath("$.requestedSanction").value("WARNING"))
            .andExpect(jsonPath("$.appliedSanction").value("LOCK_7_DAYS"))
            .andExpect(jsonPath("$.escalated").value(true));
    Instant endsAt = Instant.parse(JsonPath.read(body(locked), "$.suspensionEndsAt"));
    assertThat(endsAt)
        .isCloseTo(Instant.now().plus(7, ChronoUnit.DAYS), within(1, ChronoUnit.MINUTES));
    assertThat(notificationText(reporter)).doesNotContain("khoá");

    long third = reportedPost();
    detail(moderator, POST, third)
        .andExpect(jsonPath("$.author.activeSuspensionUntil").isNotEmpty())
        .andExpect(jsonPath("$.author.sanctionsLast90Days.locks").value(1))
        .andExpect(jsonPath("$.author.suggestedSanction").value("LOCK_30_DAYS"));
    decide(POST, third, "HIDE", "WARNING")
        .andExpect(jsonPath("$.appliedSanction").value("LOCK_30_DAYS"))
        .andExpect(jsonPath("$.escalated").value(true));
    // DB chỉ lưu mức thực áp, nên lịch sử không biết Moderator đã chọn gì.
    detail(moderator, POST, third)
        .andExpect(jsonPath("$.history", hasSize(1)))
        .andExpect(jsonPath("$.history[0].appliedSanction").value("LOCK_30_DAYS"))
        .andExpect(jsonPath("$.history[0].requestedSanction").value(nullValue()))
        .andExpect(jsonPath("$.history[0].escalated").value(nullValue()))
        .andExpect(jsonPath("$.history[0].resolvedReportCount").value(1));
  }

  @Test
  @DisplayName("UH-30 hình phạt quá 90 ngày không tính vào nâng mức")
  void warning_oldSanctionIgnored() throws Exception {
    long post = reportedPost();
    jdbcTemplate.update(
        "INSERT INTO moderation_actions (target_type, target_id, decision, reason,"
            + " content_author_account_id, author_sanction, moderator_account_id, created_at)"
            + " VALUES ('PHOTO_FEED_POST', ?, 'HIDE', ?, ?, 'WARNING', ?,"
            + " now() - interval '91 days')",
        feedPost(photographer),
        REASON,
        photographer.getId(),
        moderator.getId());

    decide(POST, post, "HIDE", "WARNING")
        .andExpect(jsonPath("$.appliedSanction").value("WARNING"));
  }

  @Test
  @DisplayName("UH-30 hai WARNING cùng lúc cho một tác giả -> một WARNING, một LOCK_7_DAYS")
  void warning_concurrentOnSameAuthor() throws Exception {
    long first = reportedPost();
    long second = reportedPost();
    String firstRevision = revision(POST, first);
    String secondRevision = revision(POST, second);

    together(
        () -> statusOf(decide(POST, first, "HIDE", "WARNING", REASON, firstRevision)),
        () -> statusOf(decide(POST, second, "HIDE", "WARNING", REASON, secondRevision)));

    assertThat(
            jdbcTemplate.queryForList(
                "SELECT author_sanction FROM moderation_actions"
                    + " WHERE content_author_account_id = ?",
                String.class,
                photographer.getId()))
        .containsExactlyInAnyOrder("WARNING", "LOCK_7_DAYS");
  }

  @Test
  @DisplayName("UC50 đang bị khoá: login, refresh -> 403 ACCOUNT_SUSPENDED; token cũ bị thu hồi")
  void lock_refusesLoginAndRefresh() throws Exception {
    givePassword(photographer);
    String refreshToken = refreshTokenOf(login(photographer).andExpect(status().isOk()));
    long post = reportedPost();

    decide(POST, post, "REMOVE", "LOCK_30_DAYS")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.escalated").value(false));

    for (ResultActions refused : List.of(login(photographer), refresh(refreshToken))) {
      expectError(refused, 403, "ACCOUNT_SUSPENDED");
      refused
          .andExpect(jsonPath("$.reason").value(REASON))
          .andExpect(jsonPath("$.suspendedUntil").isNotEmpty());
    }
    assertThat(
            count(
                "SELECT count(*) FROM refresh_tokens WHERE user_account_id = ?"
                    + " AND revoked_at IS NULL",
                photographer.getId()))
        .isZero();
    // Khoá hết hạn thì đăng nhập lại được mà không cần ai gỡ.
    jdbcTemplate.update(
        "UPDATE account_suspensions SET starts_at = now() - interval '31 days',"
            + " ends_at = now() - interval '1 day' WHERE user_account_id = ?",
        photographer.getId());
    login(photographer).andExpect(status().isOk());
    refresh(refreshToken).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC50, BR-15 khoá chủ lab hoặc Admin -> 400; WARNING cho chủ lab không tự nâng")
  void lock_notAllowedForOwner() throws Exception {
    for (UserAccount author : List.of(owner, account(UserAccountRole.ADMIN))) {
      long comment = comment(author, feedPost(photographer));
      reportSpam(reporter, COMMENT, comment);
      expectError(
          decide(COMMENT, comment, "HIDE", "LOCK_7_DAYS"), 400, "MODERATION_SANCTION_NOT_ALLOWED");
      assertThat(reportStatus(reporter, COMMENT, comment)).isEqualTo("OPEN");
    }
    for (int i = 0; i < 2; i++) {
      long post = feedPost(owner);
      reportSpam(reporter, POST, post);
      decide(POST, post, "HIDE", "WARNING")
          .andExpect(status().isCreated())
          .andExpect(jsonPath("$.appliedSanction").value("WARNING"))
          .andExpect(jsonPath("$.escalated").value(false));
    }
  }

  // ---------------------------------------------------------------- hoàn tác

  @Test
  @DisplayName("UH-31 hoàn tác HIDE: nội dung VISIBLE, gỡ khoá tạm, đăng nhập lại được, có audit")
  void restore_liftsSuspension() throws Exception {
    givePassword(photographer);
    long post = reportedPost();
    long action = idOf(decide(POST, post, "HIDE", "LOCK_7_DAYS").andExpect(status().isCreated()));
    expectError(login(photographer), 403, "ACCOUNT_SUSPENDED");

    restore(action, "Ẩn nhầm, nội dung không vi phạm.")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.decision").value("RESTORE"))
        .andExpect(jsonPath("$.revertsActionId").value(action))
        .andExpect(jsonPath("$.appliedSanction").value("NONE"));

    assertThat(postStatus(post)).isEqualTo("VISIBLE");
    login(photographer).andExpect(status().isOk());
    assertThat(
            count(
                "SELECT count(*) FROM account_suspensions WHERE moderation_action_id = ?"
                    + " AND lifted_at IS NOT NULL AND lifted_by_account_id = ?",
                action,
                moderator.getId()))
        .isEqualTo(1);
    assertThat(reportStatus(reporter, POST, post)).isEqualTo("ACTIONED");
    assertThat(moderationNotifications(photographer)).isEqualTo(2);
    assertThat(moderationNotifications(reporter)).isEqualTo(1);
    assertAudited("MODERATION_CONTENT_RESTORED", POST, post, 1);
    detail(moderator, POST, post)
        .andExpect(jsonPath("$.history", hasSize(2)))
        .andExpect(jsonPath("$.history[1].decision").value("RESTORE"))
        .andExpect(jsonPath("$.author.activeSuspensionUntil").value(nullValue()))
        .andExpect(jsonPath("$.author.sanctionsLast90Days.locks").value(0));

    expectError(restore(action, REASON), 409, "MODERATION_RESTORE_INVALID");
  }

  @Test
  @DisplayName("UH-30, UH-31 hình phạt đã hoàn tác không tính vào nâng mức")
  void restore_resetsEscalation() throws Exception {
    long first = reportedPost();
    long action = idOf(decide(POST, first, "HIDE", "WARNING"));
    restore(action, REASON).andExpect(status().isCreated());

    decide(POST, reportedPost(), "HIDE", "WARNING")
        .andExpect(jsonPath("$.appliedSanction").value("WARNING"))
        .andExpect(jsonPath("$.escalated").value(false));
  }

  @Test
  @DisplayName("UH-31 không hoàn tác được: tác giả đã tự gỡ, có quyết định mới hơn, KEEP, RESTORE")
  void restore_invalid() throws Exception {
    long removedByAuthor = reportedPost();
    long hidden = idOf(decide(POST, removedByAuthor, "HIDE", "NONE"));
    call(delete("/api/v1/feed/posts/" + removedByAuthor), photographer)
        .andExpect(status().isNoContent());
    expectError(restore(hidden, REASON), 409, "MODERATION_RESTORE_INVALID");

    long escalated = reportedPost();
    long hide = idOf(decide(POST, escalated, "HIDE", "NONE"));
    long remove = idOf(decide(POST, escalated, "REMOVE", "NONE"));
    expectError(restore(hide, REASON), 409, "MODERATION_RESTORE_INVALID");
    long restored = idOf(restore(remove, REASON).andExpect(status().isCreated()));
    expectError(restore(restored, REASON), 409, "MODERATION_RESTORE_INVALID");

    long kept = idOf(decide(POST, reportedPost(), "KEEP", "NONE"));
    expectError(restore(kept, REASON), 409, "MODERATION_RESTORE_INVALID");
    expectError(restore(Long.MAX_VALUE, REASON), 404, "RESOURCE_NOT_FOUND");
    restore(kept, "ngắn")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("reason"));
  }

  @Test
  @DisplayName("UH-31 HIDE + WARNING rồi REMOVE: hoàn tác REMOVE -> HIDDEN, WARNING vẫn nâng mức")
  void restore_removeAfterHide_returnsToHidden() throws Exception {
    long post = reportedPost();
    decide(POST, post, "HIDE", "WARNING").andExpect(status().isCreated());
    long remove = idOf(decide(POST, post, "REMOVE", "NONE").andExpect(status().isCreated()));

    restore(remove, REASON).andExpect(status().isCreated());

    assertThat(postStatus(post)).isEqualTo("HIDDEN");
    fetch("/api/v1/public/feed/posts/" + post, null).andExpect(status().isNotFound());
    assertThat(restoredAuditStatuses(post)).containsExactly("HIDDEN");
    assertThat(notificationText(photographer))
        .contains("vẫn đang bị ẩn")
        .doesNotContain("hiển thị trở lại");
    decide(POST, reportedPost(), "HIDE", "WARNING")
        .andExpect(jsonPath("$.appliedSanction").value("LOCK_7_DAYS"))
        .andExpect(jsonPath("$.escalated").value(true));
  }

  @Test
  @DisplayName("UH-31 hoàn tác REMOVE rồi hoàn tác tiếp HIDE -> VISIBLE, WARNING hết tính")
  void restore_hideAfterRestoringRemove_returnsToVisible() throws Exception {
    long post = reportedPost();
    long hide = idOf(decide(POST, post, "HIDE", "WARNING"));
    long remove = idOf(decide(POST, post, "REMOVE", "NONE"));
    restore(remove, REASON).andExpect(status().isCreated());

    restore(hide, REASON).andExpect(status().isCreated());

    assertThat(postStatus(post)).isEqualTo("VISIBLE");
    fetch("/api/v1/public/feed/posts/" + post, null).andExpect(status().isOk());
    assertThat(restoredAuditStatuses(post)).containsExactly("HIDDEN", "VISIBLE");
    assertThat(notificationText(photographer)).contains("hiển thị trở lại");
    detail(moderator, POST, post)
        .andExpect(jsonPath("$.author.sanctionsLast90Days.warnings").value(0));
    expectError(restore(hide, REASON), 409, "MODERATION_RESTORE_INVALID");
    expectError(restore(remove, REASON), 409, "MODERATION_RESTORE_INVALID");
  }

  @Test
  @DisplayName("UH-31 hoàn tác HIDE khi REMOVE còn hiệu lực -> 409, nội dung vẫn REMOVED")
  void restore_hideWhileRemoveInForce_isRefused() throws Exception {
    long post = reportedPost();
    long hide = idOf(decide(POST, post, "HIDE", "NONE"));
    decide(POST, post, "REMOVE", "NONE").andExpect(status().isCreated());

    expectError(restore(hide, REASON), 409, "MODERATION_RESTORE_INVALID");

    assertThat(postStatus(post)).isEqualTo("REMOVED");
  }

  // ---------------------------------------------------------------- bác hàng loạt

  @Test
  @DisplayName("UH-29 bác hàng loạt: chỉ báo cáo OPEN của đúng người, đúng khoảng; trọng số giảm")
  void bulkDismiss_onlyMatchingReports() throws Exception {
    long[] posts = new long[5];
    for (int i = 0; i < posts.length; i++) {
      posts[i] = feedPost(photographer);
      reportSpam(reporter, POST, posts[i]).andExpect(status().isCreated());
    }
    reportSpam(owner, POST, posts[0]);
    decide(POST, posts[4], "HIDE", "NONE").andExpect(status().isCreated());
    jdbcTemplate.update(
        "UPDATE content_reports SET created_at = now() - interval '3 days'"
            + " WHERE reporter_account_id = ? AND target_id = ?",
        reporter.getId(),
        posts[3]);
    long notified = moderationNotifications(reporter);

    bulkDismiss(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now(), REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dismissedCount").value(3));

    for (int i = 0; i < 3; i++) {
      assertThat(reportStatus(reporter, POST, posts[i])).isEqualTo("DISMISSED");
    }
    assertThat(reportStatus(reporter, POST, posts[3])).isEqualTo("OPEN");
    assertThat(reportStatus(reporter, POST, posts[4])).isEqualTo("ACTIONED");
    assertThat(reportStatus(owner, POST, posts[0])).isEqualTo("OPEN");
    assertThat(moderationNotifications(reporter)).isEqualTo(notified);
    assertAudited("MODERATION_REPORTS_BULK_DISMISSED", "USER_ACCOUNT", reporter.getId(), 1);
    detail(moderator, POST, posts[3])
        .andExpect(jsonPath("$.openReports[0].reporter.dismissedLast90Days").value(3))
        .andExpect(jsonPath("$.openReports[0].reporter.weight").value(0.5));

    String reports = "/api/v1/moderation/reporters/" + reporter.getId() + "/reports";
    fetch(reports, moderator)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(5)))
        .andExpect(jsonPath("$.content[4].targetId").value(posts[3]));
    fetch(reports + "?status=OPEN", moderator)
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].excerpt").value("Ảnh chụp Portra"));
  }

  @Test
  @DisplayName("UH-29 khoảng quá 7 ngày, ngược chiều, thiếu lý do -> 400; không có gì để bác -> 0")
  void bulkDismiss_invalidPeriod() throws Exception {
    Instant now = Instant.now();
    Instant weekAgo = now.minus(7, ChronoUnit.DAYS);
    expectError(bulkDismiss(weekAgo.minusSeconds(1), now, REASON), 400, "VALIDATION_ERROR");
    expectError(bulkDismiss(now, weekAgo, REASON), 400, "VALIDATION_ERROR");
    expectError(bulkDismiss(weekAgo, now, "ngắn"), 400, "VALIDATION_ERROR");
    bulkDismiss(weekAgo, now, REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dismissedCount").value(0));
  }

  // ---------------------------------------------------------------- append-only

  @Test
  @DisplayName("UC50, BR-32 moderation_actions chỉ INSERT: hoàn tác giữ dòng gốc, DB chặn sửa")
  void actions_areAppendOnly() throws Exception {
    long action = idOf(decide(POST, reportedPost(), "HIDE", "LOCK_7_DAYS"));
    String row = "SELECT * FROM moderation_actions WHERE id = ?";
    Map<String, Object> before = jdbcTemplate.queryForMap(row, action);

    restore(action, REASON).andExpect(status().isCreated());

    assertThat(jdbcTemplate.queryForMap(row, action)).isEqualTo(before);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE moderation_actions SET reason = reason WHERE id = ?", action))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () -> jdbcTemplate.update("DELETE FROM moderation_actions WHERE id = ?", action))
        .isInstanceOf(DataAccessException.class);
    assertThat(Arrays.stream(ModerationActionRepository.class.getMethods()).map(Method::getName))
        .containsExactlyInAnyOrder("save", "findById", "findHistory", "findSanctionsInForce");
  }

  // ---------------------------------------------------------------- hỗ trợ

  /** Bài mới của {@code photographer} đã bị {@code reporter} báo cáo. */
  private long reportedPost() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post).andExpect(status().isCreated());
    return post;
  }

  private ResultActions bulkDismiss(Instant from, Instant to, String reason) throws Exception {
    return callJson(
        post("/api/v1/moderation/reports/bulk-dismiss"),
        moderator,
        "{\"reporterAccountId\": %d, \"from\": \"%s\", \"to\": \"%s\", \"reason\": \"%s\"}"
            .formatted(reporter.getId(), from, to, reason));
  }

  private void givePassword(UserAccount account) {
    jdbcTemplate.update(
        "UPDATE user_accounts SET password_hash = ? WHERE id = ?",
        passwordEncoder.encode(PASSWORD),
        account.getId());
  }

  private ResultActions login(UserAccount account) throws Exception {
    return callJson(
        post("/api/v1/auth/login"),
        null,
        "{\"email\": \"" + account.getEmail() + "\", \"password\": \"" + PASSWORD + "\"}");
  }

  private ResultActions refresh(String refreshToken) throws Exception {
    return callJson(
        post("/api/v1/auth/refresh"), null, "{\"refreshToken\": \"" + refreshToken + "\"}");
  }

  private static String refreshTokenOf(ResultActions result) throws Exception {
    return JsonPath.read(body(result), "$.refreshToken");
  }

  /** Chạy hai lời gọi cùng lúc, trả status của từng lời gọi. */
  private static List<Integer> together(Callable<Integer> first, Callable<Integer> second)
      throws Exception {
    CyclicBarrier barrier = new CyclicBarrier(2);
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Integer> a = executor.submit(() -> afterBarrier(barrier, first));
      Future<Integer> b = executor.submit(() -> afterBarrier(barrier, second));
      return List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
    }
  }

  private static Integer afterBarrier(CyclicBarrier barrier, Callable<Integer> call)
      throws Exception {
    barrier.await(10, TimeUnit.SECONDS);
    return call.call();
  }

  private static int statusOf(ResultActions result) {
    return result.andReturn().getResponse().getStatus();
  }

  private long actionCount(String type, long id) {
    return count(
        "SELECT count(*) FROM moderation_actions WHERE target_type = ? AND target_id = ?",
        type,
        id);
  }

  private String postStatus(long postId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM photo_feed_posts WHERE id = ?", String.class, postId);
  }

  /** {@code after.status} của các audit hoàn tác trên bài, cũ nhất trước. */
  private List<String> restoredAuditStatuses(long postId) {
    return jdbcTemplate.queryForList(
        "SELECT after_data ->> 'status' FROM audit_logs"
            + " WHERE action = 'MODERATION_CONTENT_RESTORED' AND target_type = 'PHOTO_FEED_POST'"
            + " AND target_id = ? ORDER BY id",
        String.class,
        postId);
  }

  private String notificationText(UserAccount receiver) {
    return String.join(
        "\n",
        jdbcTemplate.queryForList(
            "SELECT title || ' ' || content FROM notifications WHERE user_account_id = ?"
                + " AND notification_type = 'MODERATION'",
            String.class,
            receiver.getId()));
  }

  private static void expectError(ResultActions result, int status, String errorCode)
      throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.errorCode").value(errorCode));
  }
}
