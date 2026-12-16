package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.stream.Stream;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;

/** UC49 (gửi báo cáo) và hàng đợi của UC50 trên DB thật. */
class ContentReportIntegrationTest extends ModerationIntegrationTestBase {

  private static final String MINE = "/api/v1/me/content-reports";
  private static final String QUEUE = "/api/v1/moderation/reports/queue";

  // ---------------------------------------------------------------- UC49

  @Test
  @DisplayName("UC49 báo cáo hợp lệ cả ba loại nội dung -> 201 OPEN; Expert, chủ lab gửi được")
  void submit_allSupportedTypes() throws Exception {
    long post = feedPost(photographer);
    long comment = comment(photographer, post);
    long review = review(photographer, 1);

    reportSpam(reporter, POST, post)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.targetType").value(POST))
        .andExpect(jsonPath("$.targetId").value(post))
        .andExpect(jsonPath("$.violationType").value("SPAM"))
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.outcome").value(nullValue()))
        .andExpect(jsonPath("$.createdAt").isNotEmpty());
    report(
            account(UserAccountRole.PHOTOGRAPHY_EXPERT),
            COMMENT,
            comment,
            "OTHER",
            "Quấy rối người khác")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.description").value("Quấy rối người khác"));
    reportSpam(owner, REVIEW, review).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC49 OTHER không mô tả, mô tả quá 500 ký tự, loại vi phạm lạ -> 400")
  void submit_invalidFields() throws Exception {
    long post = feedPost(photographer);
    for (String note : new String[] {null, "", "   "}) {
      report(reporter, POST, post, "OTHER", note)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.errors[0].field").value("description"));
    }
    report(reporter, POST, post, "SPAM", "a".repeat(501))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("description"));
    report(reporter, POST, post, "RUDE", null).andExpect(status().isBadRequest());
    report(reporter, POST, post, "SPAM", "a".repeat(500)).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC49 báo cáo lần hai cùng nội dung -> 409, kể cả khi báo cáo cũ đã xử lý")
  void submit_onlyOncePerContent() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post).andExpect(status().isCreated());
    expectError(reportSpam(reporter, POST, post), 409, "REPORT_ALREADY_SUBMITTED");

    decide(POST, post, "KEEP", "NONE").andExpect(status().isCreated());
    expectError(reportSpam(reporter, POST, post), 409, "REPORT_ALREADY_SUBMITTED");
  }

  @Test
  @DisplayName("UC49 báo cáo nội dung của chính mình -> 400 REPORT_OWN_CONTENT")
  void submit_ownContent() throws Exception {
    long post = feedPost(photographer);
    expectError(reportSpam(photographer, POST, post), 400, "REPORT_OWN_CONTENT");
    expectError(
        reportSpam(photographer, COMMENT, comment(photographer, post)), 400, "REPORT_OWN_CONTENT");
    expectError(
        reportSpam(photographer, REVIEW, review(photographer, 5)), 400, "REPORT_OWN_CONTENT");
  }

  @ParameterizedTest
  @ValueSource(strings = {"HIDDEN", "REMOVED"})
  @DisplayName("UC49 nội dung đã ẩn, đã gỡ hoặc không tồn tại -> 404")
  void submit_notVisible(String contentStatus) throws Exception {
    long post = feedPost(photographer);
    jdbcTemplate.update("UPDATE photo_feed_posts SET status = ? WHERE id = ?", contentStatus, post);

    expectError(reportSpam(reporter, POST, post), 404, "RESOURCE_NOT_FOUND");
    expectError(reportSpam(reporter, COMMENT, Long.MAX_VALUE), 404, "RESOURCE_NOT_FOUND");
  }

  @ParameterizedTest
  @ValueSource(strings = {"CONSIGNMENT_LISTING", "FORUM_THREAD", "FORUM_ANSWER"})
  @DisplayName("UC49, UC50 loại nội dung chưa hỗ trợ -> 400 REPORT_TARGET_NOT_SUPPORTED")
  void unsupportedTargets(String type) throws Exception {
    expectError(reportSpam(reporter, type, 1), 400, "REPORT_TARGET_NOT_SUPPORTED");
    expectError(detail(moderator, type, 1), 400, "REPORT_TARGET_NOT_SUPPORTED");
    expectError(
        decide(type, 1, "KEEP", "NONE", null, "x"), 400, "REPORT_TARGET_NOT_SUPPORTED");
    expectError(
        fetch(QUEUE + "?targetType=" + type, moderator), 400, "REPORT_TARGET_NOT_SUPPORTED");
  }

  @Test
  @DisplayName("UH-29 báo cáo thứ 21 trong ngày -> 429; báo cáo hôm trước không tính")
  void submit_dailyLimit() throws Exception {
    dismissedReports(reporter, 20, 2);
    reportSpam(reporter, POST, feedPost(photographer)).andExpect(status().isCreated());
    dismissedReports(reporter, 19, 0);

    expectError(
        reportSpam(reporter, POST, feedPost(photographer)), 429, "REPORT_DAILY_LIMIT_EXCEEDED");
  }

  @Test
  @DisplayName("UC49, BR-04 Moderator, Admin gửi báo cáo -> 403; chưa đăng nhập -> 401")
  void submit_roles() throws Exception {
    long post = feedPost(photographer);
    for (UserAccount caller : List.of(moderator, account(UserAccountRole.ADMIN))) {
      expectError(reportSpam(caller, POST, post), 403, "ACCESS_DENIED");
    }
    reportSpam(null, POST, post).andExpect(status().isUnauthorized());
    fetch(MINE, null).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC49 báo cáo của tôi: mới nhất trước, không lộ DISMISSED / ACTIONED hay hình phạt")
  void myReports_generalOutcomeOnly() throws Exception {
    long kept = feedPost(photographer);
    long hidden = feedPost(photographer);
    long open = feedPost(photographer);
    for (long post : List.of(kept, hidden, open)) {
      reportSpam(reporter, POST, post).andExpect(status().isCreated());
    }
    decide(POST, kept, "KEEP", "NONE").andExpect(status().isCreated());
    decide(POST, hidden, "HIDE", "LOCK_7_DAYS").andExpect(status().isCreated());

    ResultActions mine =
        fetch(MINE, reporter)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content", hasSize(3)))
            .andExpect(jsonPath("$.content[0].targetId").value(open))
            .andExpect(jsonPath("$.content[0].status").value("OPEN"))
            .andExpect(jsonPath("$.content[0].outcome").value(nullValue()))
            .andExpect(jsonPath("$.content[1].targetId").value(hidden))
            .andExpect(jsonPath("$.content[1].status").value("HANDLED"))
            .andExpect(jsonPath("$.content[1].outcome").value("CONTENT_ACTIONED"))
            .andExpect(jsonPath("$.content[1].handledAt").isNotEmpty())
            .andExpect(jsonPath("$.content[2].outcome").value("NO_VIOLATION"));
    for (String secret : List.of("DISMISSED", "\"ACTIONED", "LOCK_7_DAYS", "anction", REASON)) {
      mine.andExpect(content().string(Matchers.not(Matchers.containsString(secret))));
    }
    fetch(MINE, owner).andExpect(jsonPath("$.content", hasSize(0)));
  }

  // ---------------------------------------------------------------- UC50: hàng đợi

  @Test
  @DisplayName("UC50 hàng đợi gom theo nội dung, đếm báo cáo OPEN theo loại vi phạm")
  void queue_groupsByContent() throws Exception {
    long post = feedPost(photographer);
    reportSpam(reporter, POST, post);
    reportSpam(owner, POST, post);
    report(account(UserAccountRole.PHOTOGRAPHER), POST, post, "FRAUD", null);

    String row = "$.content[?(@.targetId == " + post + " && @.targetType == '" + POST + "')]";
    queue("")
        .andExpect(status().isOk())
        .andExpect(jsonPath(row, hasSize(1)))
        .andExpect(jsonPath(row + ".openReportCount").value(3))
        .andExpect(jsonPath(row + ".weightedScore").value(3.0))
        .andExpect(jsonPath(row + ".violationTypes.SPAM").value(2))
        .andExpect(jsonPath(row + ".violationTypes.FRAUD").value(1))
        .andExpect(jsonPath(row + ".contentStatus").value("VISIBLE"))
        .andExpect(jsonPath(row + ".excerpt").value("Ảnh chụp Portra"))
        .andExpect(
            jsonPath(row + ".author.accountId").value(photographer.getId().intValue()));

    decide(POST, post, "KEEP", "NONE").andExpect(status().isCreated());
    queue("").andExpect(jsonPath(row, hasSize(0)));
  }

  @Test
  @DisplayName("UH-29 người có 3 / 10 báo cáo bị bác trong 90 ngày: trọng số 0.5 / 0.2, đổi thứ tự")
  void queue_ordersByReporterWeight() throws Exception {
    UserAccount unreliable = account(UserAccountRole.PHOTOGRAPHER);
    UserAccount abuser = account(UserAccountRole.PHOTOGRAPHER);
    long byAbuser = feedPost(photographer);
    long byUnreliable = feedPost(photographer);
    long byReporter = feedPost(photographer);
    long byTwo = feedPost(photographer);
    reportSpam(abuser, POST, byAbuser);
    reportSpam(unreliable, POST, byUnreliable);
    reportSpam(reporter, POST, byReporter);
    reportSpam(reporter, POST, byTwo);
    reportSpam(unreliable, POST, byTwo);
    // Chưa ai bị bác đủ 3 lần trong 90 ngày: cùng điểm thì báo cáo cũ hơn lên trước.
    dismissedReports(unreliable, 2, 1);
    dismissedReports(abuser, 10, 91);
    assertThat(queueOrder(byAbuser, byUnreliable, byReporter, byTwo))
        .containsExactly(byTwo, byAbuser, byUnreliable, byReporter);

    dismissedReports(unreliable, 1, 1);
    dismissedReports(abuser, 10, 89);

    assertThat(queueOrder(byAbuser, byUnreliable, byReporter, byTwo))
        .containsExactly(byTwo, byReporter, byUnreliable, byAbuser);
    queue("")
        .andExpect(jsonPath(scoreOf(byTwo)).value(1.5))
        .andExpect(jsonPath(scoreOf(byUnreliable)).value(0.5))
        .andExpect(jsonPath(scoreOf(byAbuser)).value(0.2));
    detail(moderator, POST, byUnreliable)
        .andExpect(jsonPath("$.openReports[0].reporter.accountId").value(unreliable.getId()))
        .andExpect(jsonPath("$.openReports[0].reporter.dismissedLast90Days").value(3))
        .andExpect(jsonPath("$.openReports[0].reporter.weight").value(0.5));
  }

  @Test
  @DisplayName("UC50 bộ lọc targetType, violationType, minReports")
  void queue_filters() throws Exception {
    long post = feedPost(photographer);
    long comment = comment(photographer, post);
    reportSpam(reporter, POST, post);
    report(owner, POST, post, "FRAUD", null);
    reportSpam(reporter, COMMENT, comment);

    assertThat(targets("?targetType=" + COMMENT)).contains(COMMENT + comment);
    assertThat(targets("?targetType=" + COMMENT)).doesNotContain(POST + post);
    assertThat(targets("?violationType=FRAUD")).contains(POST + post);
    assertThat(targets("?violationType=FRAUD")).doesNotContain(COMMENT + comment);
    assertThat(targets("?minReports=2")).contains(POST + post).doesNotContain(COMMENT + comment);
    assertThat(targets("?targetType=" + POST + "&violationType=SPAM&minReports=3"))
        .doesNotContain(POST + post);
    queue("?minReports=0").andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("UC50 API Moderator: Photographer, Expert, chủ lab -> 403; Admin được (BR-05)")
  void moderation_roles() throws Exception {
    long post = feedPost(photographer);
    for (UserAccount caller :
        List.of(reporter, owner, account(UserAccountRole.PHOTOGRAPHY_EXPERT))) {
      fetch(QUEUE, caller).andExpect(status().isForbidden());
      detail(caller, POST, post).andExpect(status().isForbidden());
      fetch("/api/v1/moderation/reporters/" + reporter.getId() + "/reports", caller)
          .andExpect(status().isForbidden());
    }
    UserAccount admin = account(UserAccountRole.ADMIN);
    fetch(QUEUE, admin).andExpect(status().isOk());
    detail(admin, POST, post).andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- UC50: chi tiết

  @Test
  @DisplayName("UC50 chi tiết: ngữ cảnh đúng từng loại, xem được nội dung HIDDEN, không có -> 404")
  void detail_context() throws Exception {
    long post = feedPost(photographer);
    long comment = comment(reporter, post);
    long review = review(photographer, 2);
    jdbcTemplate.update(
        "UPDATE lab_reviews SET lab_reply = 'Cảm ơn bạn', lab_replied_at = now(),"
            + " status = 'HIDDEN' WHERE id = ?",
        review);
    long prPost = feedPost(owner);
    jdbcTemplate.update("UPDATE photo_feed_posts SET film_lab_id = ? WHERE id = ?", labId, prPost);
    jdbcTemplate.update("UPDATE photo_feed_posts SET film_lab_id = ? WHERE id = ?", labId, post);
    byte[] photo = png();
    jdbcTemplate.update(
        "INSERT INTO photo_feed_post_images (photo_feed_post_id, blob_key, display_order)"
            + " VALUES (?, ?, 1)",
        post,
        storageClient.upload(
            StoragePurpose.FEED_PHOTO, "anh.png", new ByteArrayInputStream(photo), photo.length));

    detail(moderator, POST, post)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.text").value("Ảnh chụp Portra"))
        .andExpect(jsonPath("$.content.imageUrls", hasSize(1)))
        .andExpect(jsonPath("$.contentRevision").isNotEmpty())
        .andExpect(jsonPath("$.context.filmLabId").doesNotExist())
        .andExpect(jsonPath("$.author.accountId").value(photographer.getId()))
        .andExpect(jsonPath("$.author.role").value("PHOTOGRAPHER"))
        .andExpect(jsonPath("$.author.activeSuspensionUntil").value(nullValue()))
        .andExpect(jsonPath("$.author.sanctionsLast90Days.warnings").value(0))
        .andExpect(jsonPath("$.author.suggestedSanction").value("WARNING"))
        .andExpect(jsonPath("$.openReports", hasSize(0)))
        .andExpect(jsonPath("$.history", hasSize(0)));
    detail(moderator, POST, prPost).andExpect(jsonPath("$.context.filmLabId").value(labId));
    detail(moderator, COMMENT, comment)
        .andExpect(jsonPath("$.context.postId").value(post))
        .andExpect(jsonPath("$.context.postExcerpt").value("Ảnh chụp Portra"));
    detail(moderator, REVIEW, review)
        .andExpect(jsonPath("$.contentStatus").value("HIDDEN"))
        .andExpect(jsonPath("$.context.filmLabId").value(labId))
        .andExpect(jsonPath("$.context.labName").value("Community Lab"))
        .andExpect(jsonPath("$.context.rating").value(2))
        .andExpect(jsonPath("$.context.labReply").value("Cảm ơn bạn"));
    expectError(detail(moderator, POST, Long.MAX_VALUE), 404, "RESOURCE_NOT_FOUND");
  }

  // ---------------------------------------------------------------- hỗ trợ

  private ResultActions queue(String query) throws Exception {
    String separator = query.isEmpty() ? "?" : "&";
    return call(get(QUEUE + query + separator + "size=100"), moderator);
  }

  /** Các dòng hàng đợi dạng {@code <targetType><targetId>}. */
  private List<String> targets(String query) throws Exception {
    String body = body(queue(query).andExpect(status().isOk()));
    List<String> types = JsonPath.read(body, "$.content[*].targetType");
    List<Number> ids = JsonPath.read(body, "$.content[*].targetId");
    return Stream.iterate(0, i -> i + 1)
        .limit(ids.size())
        .map(i -> types.get(i) + ids.get(i))
        .toList();
  }

  private List<Long> queueOrder(Long... posts) throws Exception {
    List<Number> ids = JsonPath.read(body(queue("?targetType=" + POST)), "$.content[*].targetId");
    return ids.stream().map(Number::longValue).filter(List.of(posts)::contains).toList();
  }

  private static String scoreOf(long postId) {
    return "$.content[?(@.targetId == " + postId + ")].weightedScore";
  }

  private static void expectError(ResultActions result, int status, String errorCode)
      throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.errorCode").value(errorCode));
  }
}
