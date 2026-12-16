package com.fa26se088.filmlink.controller.community;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phần chung của test báo cáo nội dung và kiểm duyệt (UC49, UC50): nội dung mẫu chèn bằng SQL, các
 * lời gọi API và dọn bảng của domain moderation.
 */
abstract class ModerationIntegrationTestBase extends CommunityIntegrationTestBase {

  static final String POST = "PHOTO_FEED_POST";
  static final String COMMENT = "PHOTO_FEED_COMMENT";
  static final String REVIEW = "LAB_REVIEW";
  static final String REASON = "Nội dung vi phạm quy định cộng đồng.";

  /** {@code target_id} giả cho báo cáo đã đóng, chỉ dùng để đếm. */
  private static final AtomicLong FAKE_TARGET_ID = new AtomicLong(9_000_000_000L);

  @Autowired TransactionTemplate transactions;

  private final List<Long> moderationAccountIds = new ArrayList<>();
  UserAccount moderator;
  UserAccount reporter;

  @BeforeEach
  void setUpModeration() {
    moderator = account(UserAccountRole.MODERATOR);
    reporter = account(UserAccountRole.PHOTOGRAPHER);
  }

  @Override
  UserAccount account(UserAccountRole role) {
    UserAccount account = super.account(role);
    moderationAccountIds.add(account.getId());
    return account;
  }

  /** Chạy trước phần dọn của lớp cha: các bảng này giữ FK tới tài khoản. */
  @AfterEach
  void cleanUpModeration() {
    Long[] ids = moderationAccountIds.toArray(Long[]::new);
    transactions.executeWithoutResult(
        tx -> {
          jdbcTemplate.update(
              "DELETE FROM account_suspensions WHERE user_account_id = ANY (?)", (Object) ids);
          jdbcTemplate.update(
              "DELETE FROM content_reports WHERE reporter_account_id = ANY (?)", (Object) ids);
          jdbcTemplate.execute(
              "ALTER TABLE moderation_actions DISABLE TRIGGER moderation_actions_append_only");
          jdbcTemplate.update(
              "DELETE FROM moderation_actions WHERE content_author_account_id = ANY (?)",
              (Object) ids);
          jdbcTemplate.execute(
              "ALTER TABLE moderation_actions ENABLE TRIGGER moderation_actions_append_only");
        });
    moderationAccountIds.clear();
  }

  // ---------------------------------------------------------------- dữ liệu

  long feedPost(UserAccount author) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO photo_feed_posts (author_account_id, caption) VALUES (?, 'Ảnh chụp Portra')"
            + " RETURNING id",
        Long.class,
        author.getId());
  }

  long comment(UserAccount author, long postId) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO photo_feed_comments (photo_feed_post_id, author_account_id, content)"
            + " VALUES (?, ?, 'Bình luận mẫu') RETURNING id",
        Long.class,
        postId,
        author.getId());
  }

  long review(UserAccount author, int rating) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO lab_reviews (service_order_id, film_lab_id, author_account_id, rating,"
            + " content) VALUES (?, ?, ?, ?, 'Đánh giá mẫu dài hơn hai mươi ký tự.') RETURNING id",
        Long.class,
        order(author, labId, "CLOSED"),
        labId,
        author.getId(),
        rating);
  }

  /** {@code count} báo cáo đã bị bác của {@code account}, xử lý cách đây {@code daysAgo} ngày. */
  void dismissedReports(UserAccount account, int count, int daysAgo) {
    for (int i = 0; i < count; i++) {
      jdbcTemplate.update(
          "INSERT INTO content_reports (reporter_account_id, target_type, target_id,"
              + " violation_type, status, handled_at, created_at)"
              + " VALUES (?, 'PHOTO_FEED_POST', ?, 'SPAM',"
              + " 'DISMISSED', now() - ? * interval '1 day', now() - ? * interval '1 day')",
          account.getId(),
          FAKE_TARGET_ID.incrementAndGet(),
          daysAgo,
          daysAgo);
    }
  }

  // ---------------------------------------------------------------- request

  ResultActions report(UserAccount caller, String type, long id, String violation, String note)
      throws Exception {
    return callJson(
        post("/api/v1/content-reports"),
        caller,
        "{\"targetType\": \"%s\", \"targetId\": %d, \"violationType\": \"%s\", \"description\": %s}"
            .formatted(type, id, violation, note == null ? "null" : "\"" + note + "\""));
  }

  ResultActions reportSpam(UserAccount caller, String type, long id) throws Exception {
    return report(caller, type, id, "SPAM", null);
  }

  ResultActions detail(UserAccount caller, String type, long id) throws Exception {
    return call(get("/api/v1/moderation/targets/" + type + "/" + id), caller);
  }

  String revision(String type, long id) throws Exception {
    return JsonPath.read(body(detail(moderator, type, id)), "$.contentRevision");
  }

  ResultActions decide(
      String type, long id, String decision, String sanction, String reason, String revision)
      throws Exception {
    return callJson(
        post("/api/v1/moderation/targets/" + type + "/" + id + "/decisions"),
        moderator,
        ("{\"decision\": \"%s\", \"authorSanction\": \"%s\", \"reason\": %s,"
                + " \"contentRevision\": \"%s\"}")
            .formatted(
                decision, sanction, reason == null ? "null" : "\"" + reason + "\"", revision));
  }

  /** Quyết định trên bản hiện tại của nội dung, có lý do hợp lệ. */
  ResultActions decide(String type, long id, String decision, String sanction) throws Exception {
    return decide(type, id, decision, sanction, REASON, revision(type, id));
  }

  ResultActions restore(long actionId, String reason) throws Exception {
    return callJson(
        post("/api/v1/moderation/actions/" + actionId + "/restore"),
        moderator,
        "{\"reason\": \"" + reason + "\"}");
  }

  // ---------------------------------------------------------------- kiểm DB

  long moderationNotifications(UserAccount receiver) {
    return count(
        "SELECT count(*) FROM notifications WHERE user_account_id = ?"
            + " AND notification_type = 'MODERATION'",
        receiver.getId());
  }

  String reportStatus(UserAccount account, String type, long id) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM content_reports WHERE reporter_account_id = ? AND target_type = ?"
            + " AND target_id = ?",
        String.class,
        account.getId(),
        type,
        id);
  }
}
