package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.controller.order.SqlStatementCounter;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.ResultActions;

/** UC41 Forum và phần nối vào cổng kiểm duyệt UC49, UC50 trên DB thật. */
class ForumIntegrationTest extends ModerationIntegrationTestBase {

  private static final String THREADS = "/api/v1/forum/threads";
  private static final String PUBLIC = "/api/v1/public/forum/threads";
  private static final String THREAD = "FORUM_THREAD";
  private static final String ANSWER = "FORUM_ANSWER";
  private static final String TITLE = "Portra 400 quá hạn chụp thế nào?";

  // ---------------------------------------------------------------- migration

  @Test
  @DisplayName("UC41 CHECK: topic sai mã, khoá thiếu người khoá hoặc thiếu thời điểm bị từ chối")
  void migration_checks() {
    long id = thread(photographer, TITLE, "OTHER");
    for (String assignment :
        List.of(
            "topic = 'GOSSIP'", "locked_at = now()", "locked_by_account_id = author_account_id")) {
      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "UPDATE forum_threads SET " + assignment + " WHERE id = ?", id))
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  @DisplayName("UC40 mô tả IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD đã theo hành vi lowConfidence")
  void migration_thresholdDescription() {
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT description FROM system_parameters"
                    + " WHERE param_key = 'IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD'",
                String.class))
        .contains("flagged lowConfidence");
  }

  @ParameterizedTest
  @EnumSource(ForumTopic.class)
  @DisplayName("UC41 cả 7 mã của ForumTopic khớp CHECK trong DB")
  void topics_matchDatabase(ForumTopic topic) throws Exception {
    create(photographer, TITLE, "Nội dung", topic.name())
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.topic").value(topic.name()));
  }

  // ---------------------------------------------------------------- thread

  @Test
  @DisplayName("UC41, BR-02 Photographer, Expert, Lab Owner tạo thread -> 201, bỏ khoảng trắng thừa")
  void createThread() throws Exception {
    create(photographer, "  " + TITLE + "  ", "  Nội dung  ", "FILM_STOCK")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.title").value(TITLE))
        .andExpect(jsonPath("$.content").value("Nội dung"))
        .andExpect(jsonPath("$.excerpt").value("Nội dung"))
        .andExpect(jsonPath("$.author.accountId").value(photographer.getId()))
        .andExpect(jsonPath("$.author.role").value("PHOTOGRAPHER"))
        .andExpect(jsonPath("$.author.expert").value(false))
        .andExpect(jsonPath("$.answerCount").value(0))
        .andExpect(jsonPath("$.hasAcceptedAnswer").value(false))
        .andExpect(jsonPath("$.acceptedAnswerId").value(nullValue()))
        .andExpect(jsonPath("$.locked").value(false))
        .andExpect(jsonPath("$.lastAnswerAt").value(nullValue()))
        .andExpect(jsonPath("$.editable").value(true))
        .andExpect(jsonPath("$.deletable").value(true));
    create(account(UserAccountRole.PHOTOGRAPHY_EXPERT), TITLE, "Nội dung", "OTHER")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.author.expert").value(true));
    create(owner, TITLE, "Nội dung", "LAB_SERVICE").andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC41 biên độ dài: tiêu đề 10–200, nội dung 1–5000 ký tự")
  void createThread_lengths() throws Exception {
    for (int length : new int[] {10, 200}) {
      create(photographer, "a".repeat(length), "x", "OTHER").andExpect(status().isCreated());
    }
    create(photographer, TITLE, "x".repeat(5000), "OTHER").andExpect(status().isCreated());
    for (String title :
        List.of("a".repeat(9), "a".repeat(201), "  " + "a".repeat(9) + "  ", "😀".repeat(5))) {
      expectField(create(photographer, title, "x", "OTHER"), "title");
    }
    for (String content : List.of("", "   ", "x".repeat(5001))) {
      expectField(create(photographer, TITLE, content, "OTHER"), "content");
    }
  }

  @Test
  @DisplayName("UC41 thiếu topic hoặc topic sai mã -> 400")
  void createThread_topicRequired() throws Exception {
    expectField(
        callJson(
            post(THREADS), photographer, "{\"title\": \"" + TITLE + "\", \"content\": \"x\"}"),
        "topic");
    create(photographer, TITLE, "x", "GOSSIP").andExpect(status().isBadRequest());
    fetch(PUBLIC + "?topic=GOSSIP", null).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("UC41 Moderator, Admin tạo thread, trả lời -> 403; Guest -> 401")
  void write_roles() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    for (UserAccount caller : List.of(moderator, account(UserAccountRole.ADMIN))) {
      expectError(create(caller, TITLE, "x", "OTHER"), 403, "ACCESS_DENIED");
      expectError(reply(caller, id, "x"), 403, "ACCESS_DENIED");
    }
    create(null, TITLE, "x", "OTHER").andExpect(status().isUnauthorized());
    reply(null, id, "x").andExpect(status().isUnauthorized());
    fetch("/api/v1/me/forum/threads", null).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC41 sửa, gỡ thread của người khác -> 404; gỡ lại vẫn 204, dòng còn trong DB")
  void updateAndRemoveThread() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    expectError(update(reporter, id, "Tiêu đề mới đủ dài"), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(call(delete(THREADS + "/" + id), reporter), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(update(photographer, Long.MAX_VALUE, TITLE), 404, "FORUM_THREAD_NOT_FOUND");

    String before = revision(THREAD, id);
    update(photographer, id, "Tiêu đề mới đủ dài")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Tiêu đề mới đủ dài"))
        .andExpect(jsonPath("$.topic").value("DEVELOPING"));
    assertThat(revision(THREAD, id)).isNotEqualTo(before);

    for (int i = 0; i < 2; i++) {
      call(delete(THREADS + "/" + id), photographer).andExpect(status().isNoContent());
    }
    assertThat(statusOf("forum_threads", id)).isEqualTo("REMOVED");
    expectError(update(photographer, id, TITLE), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(fetch(PUBLIC + "/" + id, photographer), 404, "FORUM_THREAD_NOT_FOUND");
  }

  @Test
  @DisplayName("UC41 sửa thread, câu trả lời đang HIDDEN -> 409; REMOVED -> 404; người khác -> 404")
  void update_hiddenContent() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(reporter, id);

    setStatus("forum_answers", answer, "HIDDEN");
    expectError(editAnswer(reporter, answer), 409, "FORUM_CONTENT_NOT_VISIBLE");
    expectError(editAnswer(photographer, answer), 404, "FORUM_ANSWER_NOT_FOUND");
    setStatus("forum_answers", answer, "REMOVED");
    expectError(editAnswer(reporter, answer), 404, "FORUM_ANSWER_NOT_FOUND");

    setStatus("forum_threads", id, "HIDDEN");
    expectError(update(photographer, id, TITLE), 409, "FORUM_CONTENT_NOT_VISIBLE");
    expectError(update(reporter, id, TITLE), 404, "FORUM_THREAD_NOT_FOUND");
    setStatus("forum_threads", id, "REMOVED");
    expectError(update(photographer, id, TITLE), 404, "FORUM_THREAD_NOT_FOUND");
  }

  // ---------------------------------------------------------------- danh sách

  @Test
  @DisplayName("UC05, UC41 lọc topic, unansweredOnly, q; mới nhất trước; không có HIDDEN, REMOVED")
  void list_filters() throws Exception {
    String token = token();
    long film = thread(photographer, token + " 100%_Film ĐẸP", "FILM_STOCK");
    long gear = thread(owner, token + " máy ảnh", "CAMERA_GEAR");
    for (String notVisible : List.of("HIDDEN", "REMOVED")) {
      setStatus(
          "forum_threads", thread(photographer, token + " ẩn đi", "FILM_STOCK"), notVisible);
    }
    setStatus("forum_answers", answer(reporter, gear), "HIDDEN");
    answer(reporter, film);

    assertThat(ids(search(token, "unansweredOnly", "false"))).containsExactly(gear, film);
    assertThat(ids(search(token, "topic", "FILM_STOCK"))).containsExactly(film);
    assertThat(ids(search(token, "unansweredOnly", "true"))).containsExactly(gear);
    assertThat(ids(search(token.toUpperCase() + " 100%_film đẹp", "topic", "FILM_STOCK")))
        .containsExactly(film);
    assertThat(ids(search(token + "%máy", "unansweredOnly", "false"))).isEmpty();
    for (String query : List.of("a", "a".repeat(101))) {
      expectField(search(query, "unansweredOnly", "false"), "q");
    }
    search(token, "topic", "FILM_STOCK")
        .andExpect(jsonPath("$.content[0].answerCount").value(1))
        .andExpect(jsonPath("$.content[0].lastAnswerAt").isNotEmpty())
        .andExpect(jsonPath("$.content[0].author.accountId").value(photographer.getId()))
        .andExpect(jsonPath("$.content[0].content").doesNotExist());
  }

  @Test
  @DisplayName("UC41 không N+1: số câu truy vấn trang 1 phần tử bằng trang 20 phần tử")
  void list_constantQueryCount() throws Exception {
    String token = token();
    UserAccount expert = account(UserAccountRole.PHOTOGRAPHY_EXPERT);
    // Hơn 20 phần tử: trang chưa đầy thì Spring Data bỏ câu count, số câu truy vấn sẽ lệch.
    long last = 0;
    for (int i = 0; i < 21; i++) {
      last = thread(i % 2 == 0 ? photographer : owner, token + " thread " + i, "OTHER");
      answer(expert, last);
    }
    for (int i = 0; i < 20; i++) {
      answer(i % 2 == 0 ? reporter : owner, last);
      thread(photographer, TITLE, "OTHER");
    }
    assertSameQueryCount(PUBLIC + "?q=" + token, null);
    assertSameQueryCount(PUBLIC + "/" + last + "/answers?page=0", null);
    assertSameQueryCount("/api/v1/me/forum/threads?page=0", photographer);
  }

  private void assertSameQueryCount(String path, UserAccount caller) throws Exception {
    long one = SqlStatementCounter.count(() -> fetch(path + "&size=1", caller));
    long twenty = SqlStatementCounter.count(() -> fetch(path + "&size=20", caller));
    assertThat(twenty).as(path).isEqualTo(one).isPositive();
  }

  @Test
  @DisplayName("UC41 thread của tôi: có HIDDEN, không có REMOVED, không có thread người khác")
  void myThreads() throws Exception {
    long visible = thread(photographer, TITLE, "OTHER");
    long hidden = thread(photographer, TITLE, "OTHER");
    setStatus("forum_threads", hidden, "HIDDEN");
    setStatus("forum_threads", thread(photographer, TITLE, "OTHER"), "REMOVED");
    thread(owner, TITLE, "OTHER");

    ResultActions mine = fetch("/api/v1/me/forum/threads", photographer);
    assertThat(ids(mine)).containsExactly(hidden, visible);
    mine.andExpect(jsonPath("$.content[0].status").value("HIDDEN"))
        .andExpect(jsonPath("$.content[1].status").value("VISIBLE"));
    search(TITLE, "unansweredOnly", "false")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").isNumber())
        .andExpect(jsonPath("$.content[0].status").doesNotExist());
  }

  // ---------------------------------------------------------------- câu trả lời

  @Test
  @DisplayName("UC41, BR-02 trả lời: huy hiệu Expert theo role; báo tác giả thread, trừ tự trả lời")
  void createAnswer() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    UserAccount expert = account(UserAccountRole.PHOTOGRAPHY_EXPERT);

    reply(photographer, id, "Tự trả lời").andExpect(status().isCreated());
    assertThat(communityNotifications(photographer)).isZero();
    reply(expert, id, "  Phơi dư một stop  ")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.content").value("Phơi dư một stop"))
        .andExpect(jsonPath("$.accepted").value(false))
        .andExpect(jsonPath("$.author.expert").value(true))
        .andExpect(jsonPath("$.editable").value(true));
    assertThat(communityNotifications(photographer)).isOne();

    fetch(PUBLIC + "/" + id + "/answers", expert)
        .andExpect(jsonPath("$.content", hasSize(2)))
        .andExpect(jsonPath("$.content[0].author.expert").value(false))
        .andExpect(jsonPath("$.content[0].deletable").value(false))
        .andExpect(jsonPath("$.content[1].author.expert").value(true))
        .andExpect(jsonPath("$.content[1].deletable").value(true));
    for (String content : List.of(" ", "x".repeat(5001))) {
      expectField(reply(expert, id, content), "content");
    }
    reply(expert, id, "x".repeat(5000)).andExpect(status().isCreated());
  }

  @ParameterizedTest
  @ValueSource(strings = {"HIDDEN", "REMOVED"})
  @DisplayName("UC41 thread không hiển thị -> 404 cả thread, câu trả lời; khôi phục thì hiện lại")
  void hiddenThread_hidesAnswers(String notVisible) throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(reporter, id);
    setStatus("forum_threads", id, notVisible);

    expectError(fetch(PUBLIC + "/" + id, null), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(fetch(PUBLIC + "/" + id + "/answers", null), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(reply(reporter, id, "x"), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(editAnswer(reporter, answer), 404, "FORUM_ANSWER_NOT_FOUND");
    assertThat(statusOf("forum_answers", answer)).isEqualTo("VISIBLE");

    setStatus("forum_threads", id, "VISIBLE");
    assertThat(ids(fetch(PUBLIC + "/" + id + "/answers", null))).containsExactly(answer);
  }

  @Test
  @DisplayName("UC41 sửa, gỡ câu trả lời: của người khác -> 404; gỡ lại vẫn 204")
  void updateAndRemoveAnswer() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(reporter, id);
    expectError(editAnswer(photographer, answer), 404, "FORUM_ANSWER_NOT_FOUND");
    expectError(removeAnswer(photographer, answer), 404, "FORUM_ANSWER_NOT_FOUND");
    editAnswer(reporter, answer)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").value("Đã sửa"));

    setStatus("forum_answers", answer, "HIDDEN");
    for (int i = 0; i < 2; i++) {
      removeAnswer(reporter, answer).andExpect(status().isNoContent());
    }
    assertThat(statusOf("forum_answers", answer)).isEqualTo("REMOVED");
    fetch(PUBLIC + "/" + id, null).andExpect(jsonPath("$.answerCount").value(0));
  }

  // ---------------------------------------------------------------- câu trả lời hay nhất

  @Test
  @DisplayName("UC41 chọn, đổi, bỏ chọn câu hay nhất; câu hay nhất đứng đầu; báo người được chọn")
  void acceptAnswer() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long first = answer(owner, id);
    long second = answer(reporter, id);
    long third = answer(reporter, id);
    String revision = revision(THREAD, id);

    accept(photographer, id, second)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.acceptedAnswerId").value(second))
        .andExpect(jsonPath("$.hasAcceptedAnswer").value(true));
    accept(photographer, id, second).andExpect(status().isOk());
    assertThat(communityNotifications(reporter)).isOne();
    assertThat(revision(THREAD, id)).as("chọn câu không phải sửa nội dung").isEqualTo(revision);
    ResultActions answers = fetch(PUBLIC + "/" + id + "/answers", null);
    assertThat(ids(answers)).containsExactly(second, first, third);
    answers
        .andExpect(jsonPath("$.content[0].accepted").value(true))
        .andExpect(jsonPath("$.content[1].accepted").value(false));

    accept(photographer, id, first).andExpect(jsonPath("$.acceptedAnswerId").value(first));
    for (int i = 0; i < 2; i++) {
      call(delete(THREADS + "/" + id + "/accepted-answer"), photographer)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.acceptedAnswerId").value(nullValue()));
    }
    assertThat(ids(fetch(PUBLIC + "/" + id + "/answers", null)))
        .containsExactly(first, second, third);
  }

  @Test
  @DisplayName("UC41 người khác chọn -> 404; câu của mình, thread khác, đang ẩn, không có -> 422")
  void acceptAnswer_invalid() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long valid = answer(reporter, id);
    long hidden = answer(reporter, id);
    setStatus("forum_answers", hidden, "HIDDEN");
    long elsewhere = answer(reporter, thread(photographer, TITLE, "OTHER"));

    expectError(accept(reporter, id, valid), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(
        call(delete(THREADS + "/" + id + "/accepted-answer"), reporter),
        404,
        "FORUM_THREAD_NOT_FOUND");
    for (long answer : new long[] {answer(photographer, id), elsewhere, hidden, Long.MAX_VALUE}) {
      expectError(accept(photographer, id, answer), 422, "FORUM_ANSWER_NOT_ACCEPTABLE");
    }
    expectField(
        callJson(put(THREADS + "/" + id + "/accepted-answer"), photographer, "{}"), "answerId");
  }

  @Test
  @DisplayName("UC41 câu đã chọn bị ẩn -> acceptedAnswerId null; tác giả gỡ câu đó -> bỏ chọn")
  void acceptedAnswer_noLongerVisible() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(reporter, id);
    accept(photographer, id, answer).andExpect(status().isOk());

    setStatus("forum_answers", answer, "HIDDEN");
    fetch(PUBLIC + "/" + id, null)
        .andExpect(jsonPath("$.acceptedAnswerId").value(nullValue()))
        .andExpect(jsonPath("$.hasAcceptedAnswer").value(false));
    accept(photographer, id, answer(owner, id)).andExpect(status().isOk());

    setStatus("forum_answers", answer, "VISIBLE");
    accept(photographer, id, answer).andExpect(status().isOk());
    removeAnswer(reporter, answer).andExpect(status().isNoContent());
    assertThat(statusOf("forum_answers", answer)).isEqualTo("REMOVED");
    assertThat(
            count(
                "SELECT count(*) FROM forum_threads WHERE id = ? AND accepted_answer_id IS NULL",
                id))
        .isOne();
  }

  // ---------------------------------------------------------------- khoá

  @Test
  @DisplayName("UC41, BR-15, BR-32 Moderator khoá, mở khoá: audit, báo tác giả; khoá lần hai -> 409")
  void lockAndUnlock() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    expectError(unlock(moderator, id), 409, "FORUM_THREAD_LOCK_INVALID");
    String revision = revision(THREAD, id);

    lock(moderator, id, REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.locked").value(true))
        .andExpect(jsonPath("$.lockedAt").isNotEmpty());
    assertThat(revision(THREAD, id)).as("khoá không phải sửa nội dung").isEqualTo(revision);
    expectError(lock(moderator, id, REASON), 409, "FORUM_THREAD_LOCK_INVALID");
    assertAudited("FORUM_THREAD_LOCKED", THREAD, id, 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT reason FROM audit_logs WHERE action = 'FORUM_THREAD_LOCKED'"
                    + " AND target_id = ?",
                String.class,
                id))
        .isEqualTo(REASON);

    unlock(account(UserAccountRole.ADMIN), id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.locked").value(false))
        .andExpect(jsonPath("$.lockedAt").value(nullValue()));
    assertAudited("FORUM_THREAD_UNLOCKED", THREAD, id, 1);
    assertThat(communityNotifications(photographer)).isEqualTo(2);
    reply(reporter, id, "Trả lời lại được").andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC41 khoá: Photographer -> 403; lý do 9 hoặc 301 ký tự -> 400; không có -> 404")
  void lock_invalid() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    expectError(lock(photographer, id, REASON), 403, "ACCESS_DENIED");
    expectError(unlock(photographer, id), 403, "ACCESS_DENIED");
    for (String reason : List.of("a".repeat(9), "a".repeat(301), " " + "a".repeat(9) + " ")) {
      expectField(lock(moderator, id, reason), "reason");
    }
    expectError(lock(moderator, Long.MAX_VALUE, REASON), 404, "FORUM_THREAD_NOT_FOUND");
    lock(moderator, id, "a".repeat(300)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("UC41 thread khoá: trả lời, sửa -> 409; vẫn xem, chọn câu hay nhất và gỡ được")
  void lockedThread_rules() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(reporter, id);
    lock(moderator, id, REASON).andExpect(status().isOk());

    expectError(reply(reporter, id, "x"), 409, "FORUM_THREAD_LOCKED");
    expectError(update(photographer, id, TITLE), 409, "FORUM_THREAD_LOCKED");
    expectError(editAnswer(reporter, answer), 409, "FORUM_THREAD_LOCKED");
    fetch(PUBLIC + "/" + id, photographer)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.locked").value(true))
        .andExpect(jsonPath("$.editable").value(false))
        .andExpect(jsonPath("$.deletable").value(true));
    fetch(PUBLIC + "/" + id + "/answers", reporter)
        .andExpect(jsonPath("$.content[0].editable").value(false))
        .andExpect(jsonPath("$.content[0].deletable").value(true));
    accept(photographer, id, answer).andExpect(status().isOk());
    removeAnswer(reporter, answer).andExpect(status().isNoContent());
    call(delete(THREADS + "/" + id), photographer).andExpect(status().isNoContent());
  }

  // ---------------------------------------------------------------- cổng kiểm duyệt

  @Test
  @DisplayName("UC49, UC50 thread: báo cáo -> hàng chờ -> ẩn -> 404 -> khôi phục -> hiện lại")
  void moderation_thread() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    answer(owner, id);
    expectError(reportSpam(photographer, THREAD, id), 400, "REPORT_OWN_CONTENT");
    reportSpam(reporter, THREAD, id).andExpect(status().isCreated());
    detail(moderator, THREAD, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.author.accountId").value(photographer.getId()));
    assertThat(queuedTargets(THREAD)).contains(id);

    ResultActions hidden = decide(THREAD, id, "HIDE", "WARNING").andExpect(status().isCreated());
    assertAudited("MODERATION_CONTENT_HIDDEN", THREAD, id, 1);
    expectError(fetch(PUBLIC + "/" + id, null), 404, "FORUM_THREAD_NOT_FOUND");
    expectError(fetch(PUBLIC + "/" + id + "/answers", null), 404, "FORUM_THREAD_NOT_FOUND");

    restore(idOf(hidden), REASON).andExpect(status().isCreated());
    fetch(PUBLIC + "/" + id, null).andExpect(jsonPath("$.answerCount").value(1));
  }

  @Test
  @DisplayName("UC49, UC50 câu trả lời: báo cáo -> có ngữ cảnh thread -> ẩn -> khôi phục")
  void moderation_answer() throws Exception {
    long id = thread(photographer, TITLE, "OTHER");
    long answer = answer(owner, id);
    expectError(reportSpam(owner, ANSWER, answer), 400, "REPORT_OWN_CONTENT");
    reportSpam(reporter, ANSWER, answer).andExpect(status().isCreated());
    String detail = body(detail(moderator, ANSWER, answer).andExpect(status().isOk()));
    assertThat(JsonPath.<List<Number>>read(detail, "$..threadId"))
        .extracting(Number::longValue)
        .containsExactly(id);
    assertThat(JsonPath.<List<String>>read(detail, "$..threadTitle")).containsExactly(TITLE);
    assertThat(queuedTargets(ANSWER)).contains(answer);

    ResultActions hidden = decide(ANSWER, answer, "HIDE", "NONE").andExpect(status().isCreated());
    assertThat(ids(fetch(PUBLIC + "/" + id + "/answers", null))).isEmpty();
    restore(idOf(hidden), REASON).andExpect(status().isCreated());
    assertThat(ids(fetch(PUBLIC + "/" + id + "/answers", null))).containsExactly(answer);
  }

  private List<Long> queuedTargets(String type) throws Exception {
    List<Number> targets =
        JsonPath.read(
            body(fetch("/api/v1/moderation/reports/queue?size=100&targetType=" + type, moderator)),
            "$.content[*].targetId");
    return targets.stream().map(Number::longValue).toList();
  }

  // ---------------------------------------------------------------- dữ liệu và request

  private static String token() {
    return "f" + UUID.randomUUID().toString().replace("-", "");
  }

  private long thread(UserAccount author, String title, String topic) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO forum_threads (author_account_id, title, content, topic)"
            + " VALUES (?, ?, 'Nội dung thread mẫu', ?) RETURNING id",
        Long.class,
        author.getId(),
        title,
        topic);
  }

  private long answer(UserAccount author, long threadId) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO forum_answers (forum_thread_id, author_account_id, content)"
            + " VALUES (?, ?, 'Câu trả lời mẫu') RETURNING id",
        Long.class,
        threadId,
        author.getId());
  }

  private void setStatus(String table, long id, String contentStatus) {
    jdbcTemplate.update("UPDATE " + table + " SET status = ? WHERE id = ?", contentStatus, id);
  }

  private String statusOf(String table, long id) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM " + table + " WHERE id = ?", String.class, id);
  }

  private ResultActions create(UserAccount caller, String title, String content, String topic)
      throws Exception {
    return callJson(post(THREADS), caller, threadJson(title, content, topic));
  }

  private ResultActions update(UserAccount caller, long id, String title) throws Exception {
    return callJson(
        put(THREADS + "/" + id), caller, threadJson(title, "Nội dung mới", "DEVELOPING"));
  }

  private static String threadJson(String title, String content, String topic) {
    return "{\"title\": \"%s\", \"content\": \"%s\", \"topic\": \"%s\"}"
        .formatted(title, content, topic);
  }

  private ResultActions search(String query, String name, String value) throws Exception {
    return call(get(PUBLIC).param("q", query).param(name, value), null);
  }

  private ResultActions reply(UserAccount caller, long threadId, String content) throws Exception {
    return callJson(
        post(THREADS + "/" + threadId + "/answers"), caller, "{\"content\": \"" + content + "\"}");
  }

  private ResultActions editAnswer(UserAccount caller, long answerId) throws Exception {
    return callJson(
        put("/api/v1/forum/answers/" + answerId), caller, "{\"content\": \"Đã sửa\"}");
  }

  private ResultActions removeAnswer(UserAccount caller, long answerId) throws Exception {
    return call(delete("/api/v1/forum/answers/" + answerId), caller);
  }

  private ResultActions accept(UserAccount caller, long threadId, long answerId) throws Exception {
    return callJson(
        put(THREADS + "/" + threadId + "/accepted-answer"),
        caller,
        "{\"answerId\": " + answerId + "}");
  }

  private ResultActions lock(UserAccount caller, long threadId, String reason) throws Exception {
    return callJson(
        post("/api/v1/moderation/forum-threads/" + threadId + "/lock"),
        caller,
        "{\"reason\": \"" + reason + "\"}");
  }

  private ResultActions unlock(UserAccount caller, long threadId) throws Exception {
    return call(post("/api/v1/moderation/forum-threads/" + threadId + "/unlock"), caller);
  }

  private static void expectError(ResultActions result, int httpStatus, String errorCode)
      throws Exception {
    result
        .andExpect(status().is(httpStatus))
        .andExpect(jsonPath("$.errorCode").value(errorCode));
  }

  private static void expectField(ResultActions result, String field) throws Exception {
    expectError(result, 400, "VALIDATION_ERROR");
    result.andExpect(jsonPath("$.errors[0].field").value(field));
  }
}
