package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient.EmbeddingResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.service.ai.KnowledgeBaseIndexer;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent;
import com.fa26se088.filmlink.service.community.event.ExpertArticleKnowledgeBaseChangedEvent.Action;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC42, UC43, UC44 trên DB thật: Expert viết bài, đề xuất vào Knowledge Base, Moderator duyệt.
 * {@link KnowledgeBaseIndexer} là spy của bean thật, embedding lấy từ LLM mock, nên test thấy được
 * cả lời gọi từ listener lẫn chunk đã ghi vào DB sau commit.
 */
class ExpertArticleIntegrationTest extends CommunityIntegrationTestBase {

  private static final String ARTICLES = "/api/v1/expert-articles";
  private static final String PUBLIC = "/api/v1/public/expert-articles";
  private static final String MINE = "/api/v1/me/expert-articles";
  private static final String MODERATION = "/api/v1/moderation/knowledge-base/articles";
  private static final String CONTENT = "Cách push Portra 400 thêm một stop. ".repeat(10).strip();
  private static final String REASON = "Nội dung chưa có nguồn tham khảo.";

  @MockitoSpyBean private KnowledgeBaseIndexer knowledgeBaseIndexer;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;

  private final List<Long> authorIds = new ArrayList<>();
  private UserAccount expert;
  private UserAccount moderator;

  @BeforeEach
  void setUp() {
    expert = expert();
    moderator = account(UserAccountRole.MODERATOR);
    when(llmClient.isAvailable()).thenReturn(true);
    when(llmClient.embed(anyList(), anyString()))
        .thenAnswer(
            invocation -> {
              List<String> texts = invocation.getArgument(0);
              return new EmbeddingResult(
                  texts.stream().map(text -> vector()).toList(), invocation.getArgument(1), 10);
            });
  }

  /** Chạy trước phần dọn của lớp cha: bài giữ FK tới tài khoản. */
  @AfterEach
  void deleteArticles() {
    authorIds.forEach(
        id -> jdbcTemplate.update("DELETE FROM expert_articles WHERE author_account_id = ?", id));
    authorIds.clear();
  }

  // ---------------------------------------------------------------- UC42

  @Test
  @DisplayName("UC42 Expert đăng bài -> 201, PUBLISHED, chưa vào KB, hiện ngay ở /public")
  void create_isPublishedImmediately() throws Exception {
    long id =
        idOf(
            write(expert, "  Push Portra 400 thêm một stop ", CONTENT)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Push Portra 400 thêm một stop"))
                .andExpect(jsonPath("$.category").value("TUTORIAL"))
                .andExpect(jsonPath("$.content").value(CONTENT))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.kbStatus").value("NOT_SUBMITTED"))
                .andExpect(jsonPath("$.inKnowledgeBase").value(false))
                .andExpect(jsonPath("$.author.displayName").value("Lab Tester"))
                .andExpect(jsonPath("$.author.expert").value(true))
                .andExpect(jsonPath("$.editable").value(true)));

    fetch(PUBLIC + "/" + id, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").value(CONTENT))
        .andExpect(jsonPath("$.editable").value(false));
    fetch(MINE, expert)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].id").value(id))
        .andExpect(jsonPath("$.content[0].content").doesNotExist())
        .andExpect(jsonPath("$.content[0].excerpt").isNotEmpty());
  }

  @Test
  @DisplayName("UC42 chỉ PHOTOGRAPHY_EXPERT viết bài: role khác -> 403, không token -> 401")
  void create_onlyExpert() throws Exception {
    for (UserAccount caller :
        List.of(photographer, owner, moderator, account(UserAccountRole.ADMIN))) {
      write(caller, "Tiêu đề đủ dài", CONTENT)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    }
    write(null, "Tiêu đề đủ dài", CONTENT).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC42 tiêu đề / nội dung sai độ dài, loại bài lạ -> 400")
  void create_invalidFields() throws Exception {
    write(expert, "Ngắn", CONTENT)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("title"));
    write(expert, "Ngắn" + " ".repeat(20), CONTENT)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("title"));
    write(expert, "T".repeat(201), CONTENT).andExpect(status().isBadRequest());
    write(expert, "Tiêu đề đủ dài", "a".repeat(99))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("content"));
    write(expert, "Tiêu đề đủ dài", "a".repeat(30001)).andExpect(status().isBadRequest());
    write(expert, "Tiêu đề đủ dài", "a".repeat(30000)).andExpect(status().isCreated());
    callJson(post(ARTICLES), expert, article("Tiêu đề đủ dài", "NEWS", CONTENT))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  @Test
  @DisplayName("UC42 sửa bài thay toàn bộ; bài của Expert khác -> 404")
  void update_onlyAuthor() throws Exception {
    long id = published();

    callJson(
            put(ARTICLES + "/" + id),
            expert,
            article("Đánh giá ống kính 50mm", "LENS_REVIEW", CONTENT + " Sửa."))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Đánh giá ống kính 50mm"))
        .andExpect(jsonPath("$.category").value("LENS_REVIEW"))
        .andExpect(jsonPath("$.content").value(CONTENT + " Sửa."))
        .andExpect(jsonPath("$.kbStatus").value("NOT_SUBMITTED"));

    UserAccount other = expert();
    edit(other, id).andExpect(status().isNotFound());
    call(delete(ARTICLES + "/" + id), other).andExpect(status().isNotFound());
    submit(other, id).andExpect(status().isNotFound());
    verify(knowledgeBaseIndexer, never()).removeArticle(any());
  }

  @Test
  @DisplayName("UC42 gỡ bài -> 204, không còn ở /public, gỡ lại vẫn 204, sửa -> 404")
  void remove_hidesArticle() throws Exception {
    long id = published();

    call(delete(ARTICLES + "/" + id), expert).andExpect(status().isNoContent());
    call(delete(ARTICLES + "/" + id), expert).andExpect(status().isNoContent());

    fetch(PUBLIC + "/" + id, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    assertThat(ids(fetch(PUBLIC + "?size=100", null))).doesNotContain(id);
    fetch(MINE, expert)
        .andExpect(jsonPath("$.content[0].status").value("REMOVED"))
        .andExpect(jsonPath("$.content[0].editable").value(false));
    edit(expert, id).andExpect(status().isNotFound());
    assertAudited("EXPERT_ARTICLE_REMOVED", "EXPERT_ARTICLE", id, 1);
    verify(knowledgeBaseIndexer, never()).removeArticle(any());
  }

  @Test
  @DisplayName("UC42 danh sách công khai: mới nhất trước, lọc category, q tìm trong tiêu đề")
  void publicList_filters() throws Exception {
    String marker = UUID.randomUUID().toString().substring(0, 8);
    long first = idOf(write(expert, "Ảnh Đẹp 100% " + marker, CONTENT));
    long second =
        idOf(
            callJson(
                post(ARTICLES),
                expert,
                article("Review HP5 " + marker, "FILM_REVIEW", CONTENT)));

    assertThat(ids(search(marker.toUpperCase(), null))).containsExactly(second, first);
    assertThat(ids(search(marker, "FILM_REVIEW"))).containsExactly(second);
    assertThat(ids(search("ảnh đẹp 100% " + marker, null))).containsExactly(first);
    assertThat(ids(search("100_ " + marker, null))).isEmpty();
    search(marker, null)
        .andExpect(jsonPath("$.content[0].content").doesNotExist())
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  // ---------------------------------------------------------------- UC43

  @Test
  @DisplayName("UC43 đề xuất khi NOT_SUBMITTED, REJECTED, WITHDRAWN -> PENDING_REVIEW")
  void submit_fromAllowedStates() throws Exception {
    long id = published();
    submit(expert, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("PENDING_REVIEW"));

    reject(moderator, id, REASON).andExpect(status().isOk());
    submit(expert, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("PENDING_REVIEW"))
        .andExpect(jsonPath("$.kbRejectionReason").doesNotExist());

    moderate(moderator, id, "approve").andExpect(status().isOk());
    moderate(moderator, id, "withdraw").andExpect(status().isOk());
    submit(expert, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("PENDING_REVIEW"));
  }

  @Test
  @DisplayName("UC43 đề xuất bài đang chờ duyệt, đã duyệt hoặc đã gỡ -> 409")
  void submit_fromInvalidStates() throws Exception {
    long id = pending();
    expectSubmissionInvalid(id);
    moderate(moderator, id, "approve").andExpect(status().isOk());
    expectSubmissionInvalid(id);

    long removed = published();
    call(delete(ARTICLES + "/" + removed), expert).andExpect(status().isNoContent());
    expectSubmissionInvalid(removed);
  }

  // ---------------------------------------------------------------- UC44

  @Test
  @DisplayName("UC44 duyệt bài -> APPROVED, INDEX đúng bài sau commit, ghi chunk, báo tác giả")
  void approve_indexesArticleAfterCommit() throws Exception {
    long id = pending();
    long other = pending();
    verify(knowledgeBaseIndexer, never()).indexArticle(any());

    moderate(moderator, id, "approve")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("APPROVED"))
        .andExpect(jsonPath("$.inKnowledgeBase").value(true));

    verify(knowledgeBaseIndexer).indexArticle(id);
    verify(knowledgeBaseIndexer, never()).indexArticle(other);
    verify(knowledgeBaseIndexer, never()).reindexAll();
    // Indexer đọc bài bằng transaction riêng và chỉ ghi chunk khi thấy APPROVED đã commit.
    assertThat(chunks(id)).isPositive();
    assertThat(chunks(other)).isZero();
    assertThat(communityNotifications(expert)).isEqualTo(1);
    assertAudited("EXPERT_ARTICLE_KB_APPROVED", "EXPERT_ARTICLE", id, 1);
    fetch(PUBLIC + "/" + id, null).andExpect(jsonPath("$.inKnowledgeBase").value(true));
  }

  @Test
  @DisplayName("UC44 transaction rollback -> listener không gọi indexer")
  void rollback_doesNotReachIndexer() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          eventPublisher.publishEvent(new ExpertArticleKnowledgeBaseChangedEvent(1L, Action.INDEX));
          eventPublisher.publishEvent(
              new ExpertArticleKnowledgeBaseChangedEvent(1L, Action.REMOVE));
          tx.setRollbackOnly();
        });

    verify(knowledgeBaseIndexer, never()).indexArticle(any());
    verify(knowledgeBaseIndexer, never()).removeArticle(any());
  }

  @Test
  @DisplayName("UC44 embedding lỗi hoặc LLM chưa cấu hình -> bài vẫn được duyệt, chưa có chunk")
  void approve_survivesIndexingFailure() throws Exception {
    long id = pending();
    when(llmClient.embed(anyList(), anyString())).thenThrow(new LlmClientException("timeout"));
    moderate(moderator, id, "approve")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("APPROVED"));
    assertThat(chunks(id)).isZero();

    long second = pending();
    when(llmClient.isAvailable()).thenReturn(false);
    moderate(moderator, second, "approve").andExpect(status().isOk());
    assertThat(kbStatus(second)).isEqualTo("APPROVED");
    assertThat(chunks(second)).isZero();
  }

  @Test
  @DisplayName("UC42, UC44 sửa bài APPROVED -> PENDING_REVIEW, REMOVE, xoá chunk")
  void updateApproved_returnsToReview() throws Exception {
    long id = approved();

    edit(expert, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("PENDING_REVIEW"))
        .andExpect(jsonPath("$.inKnowledgeBase").value(false));

    verify(knowledgeBaseIndexer).removeArticle(id);
    assertThat(chunks(id)).isZero();
    assertThat(ids(queue(moderator, "?size=100"))).contains(id);
  }

  @Test
  @DisplayName("UC42, UC44 gỡ bài APPROVED -> REMOVE, xoá chunk kể cả khi LLM không dùng được")
  void removeApproved_removesChunks() throws Exception {
    long id = approved();
    when(llmClient.isAvailable()).thenReturn(false);

    call(delete(ARTICLES + "/" + id), expert).andExpect(status().isNoContent());

    verify(knowledgeBaseIndexer).removeArticle(id);
    assertThat(chunks(id)).isZero();
    assertThat(kbStatus(id)).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("UC44 rút bài -> WITHDRAWN, REMOVE, bài vẫn hiện công khai; rút lại -> 409")
  void withdraw_removesChunks() throws Exception {
    long id = approved();

    moderate(moderator, id, "withdraw")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("WITHDRAWN"))
        .andExpect(jsonPath("$.status").value("PUBLISHED"));

    verify(knowledgeBaseIndexer).removeArticle(id);
    assertThat(chunks(id)).isZero();
    assertAudited("EXPERT_ARTICLE_KB_WITHDRAWN", "EXPERT_ARTICLE", id, 1);
    fetch(PUBLIC + "/" + id, null).andExpect(status().isOk());
    expectReviewInvalid(moderate(moderator, id, "withdraw"));
  }

  @Test
  @DisplayName("UC44 từ chối kèm lý do: tác giả và Moderator thấy lý do, người khác thì không")
  void reject_reasonVisibility() throws Exception {
    long id = pending();

    reject(moderator, id, REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("REJECTED"))
        .andExpect(jsonPath("$.kbRejectionReason").value(REASON));

    fetch(MINE, expert).andExpect(jsonPath("$.content[0].kbRejectionReason").value(REASON));
    fetch(PUBLIC + "/" + id, moderator).andExpect(jsonPath("$.kbRejectionReason").value(REASON));
    fetch(PUBLIC + "/" + id, photographer)
        .andExpect(jsonPath("$.kbRejectionReason").doesNotExist());
    fetch(PUBLIC + "/" + id, null).andExpect(jsonPath("$.kbRejectionReason").doesNotExist());
    assertThat(communityNotifications(expert)).isEqualTo(1);
    assertAudited("EXPERT_ARTICLE_KB_REJECTED", "EXPERT_ARTICLE", id, 1);
    verify(knowledgeBaseIndexer, never()).indexArticle(any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "ngắn", "ngắn            "})
  @DisplayName("UC44 từ chối với lý do trống hoặc dưới 10 ký tự -> 400")
  void reject_reasonTooShort(String reason) throws Exception {
    long id = pending();

    reject(moderator, id, reason)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("reason"));
    assertThat(kbStatus(id)).isEqualTo("PENDING_REVIEW");
  }

  @Test
  @DisplayName("UC44 duyệt / từ chối bài không chờ duyệt, rút bài chưa duyệt -> 409")
  void review_invalidStates() throws Exception {
    long id = published();
    expectReviewInvalid(moderate(moderator, id, "approve"));
    expectReviewInvalid(reject(moderator, id, REASON));
    expectReviewInvalid(moderate(moderator, id, "withdraw"));

    long removed = pending();
    call(delete(ARTICLES + "/" + removed), expert).andExpect(status().isNoContent());
    expectReviewInvalid(moderate(moderator, removed, "approve"));
    moderate(moderator, Long.MAX_VALUE, "approve").andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("UC44 tác giả sửa sau khi Moderator lấy hàng đợi -> version cũ 409, không chunk")
  void review_staleVersion() throws Exception {
    long id = pending();
    int staleVersion = queuedVersion(id);
    edit(expert, id)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kbStatus").value("PENDING_REVIEW"));
    String approvePath = MODERATION + "/" + id + "/approve";

    expectArticleEdited(
        callJson(post(approvePath), moderator, "{\"version\": " + staleVersion + "}"));
    expectArticleEdited(
        callJson(
            post(MODERATION + "/" + id + "/reject"), moderator, rejectBody(staleVersion, REASON)));

    assertThat(kbStatus(id)).isEqualTo("PENDING_REVIEW");
    assertThat(chunks(id)).isZero();
    verify(knowledgeBaseIndexer, never()).indexArticle(any());
    assertThat(communityNotifications(expert)).isZero();

    // Tải lại hàng đợi thì duyệt được.
    callJson(post(approvePath), moderator, "{\"version\": " + queuedVersion(id) + "}")
        .andExpect(status().isOk());
    assertThat(chunks(id)).isPositive();
  }

  @Test
  @DisplayName("UC44 duyệt / từ chối thiếu version -> 400")
  void review_missingVersion() throws Exception {
    long id = pending();
    for (String path : List.of("/approve", "/reject")) {
      callJson(
              post(MODERATION + "/" + id + path), moderator, "{\"reason\": \"" + REASON + "\"}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("version"));
    }
    assertThat(kbStatus(id)).isEqualTo("PENDING_REVIEW");
  }

  @Test
  @DisplayName("UC44 hàng đợi mặc định PENDING_REVIEW, cũ nhất trước, không có bài đã gỡ")
  void queue_oldestFirst() throws Exception {
    long second = published();
    long first = pending();
    submit(expert, second).andExpect(status().isOk());
    long removed = pending();
    call(delete(ARTICLES + "/" + removed), expert).andExpect(status().isNoContent());
    long approved = approved();

    List<Long> pendingIds = ids(queue(moderator, "?size=100").andExpect(status().isOk()));
    assertThat(pendingIds).containsSubsequence(first, second).doesNotContain(removed, approved);
    assertThat(ids(queue(moderator, "?size=100&kbStatus=APPROVED")))
        .contains(approved)
        .doesNotContain(first, second);
  }

  @Test
  @DisplayName("UC44 Admin duyệt được (BR-05); Expert, Photographer, chủ lab -> 403")
  void moderation_roles() throws Exception {
    long id = pending();
    for (UserAccount caller : List.of(expert, photographer, owner)) {
      queue(caller, "").andExpect(status().isForbidden());
      moderate(caller, id, "approve").andExpect(status().isForbidden());
      reject(caller, id, REASON).andExpect(status().isForbidden());
      moderate(caller, id, "withdraw").andExpect(status().isForbidden());
    }
    moderate(account(UserAccountRole.ADMIN), id, "approve").andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- hỗ trợ

  private UserAccount expert() {
    UserAccount account = account(UserAccountRole.PHOTOGRAPHY_EXPERT);
    authorIds.add(account.getId());
    return account;
  }

  private long published() throws Exception {
    return idOf(write(expert, "Push Portra 400 thêm một stop", CONTENT));
  }

  private long pending() throws Exception {
    long id = published();
    submit(expert, id).andExpect(status().isOk());
    return id;
  }

  /** Bài đã duyệt và có chunk; lời gọi indexer lúc chuẩn bị không tính vào {@code verify}. */
  private long approved() throws Exception {
    long id = pending();
    moderate(moderator, id, "approve").andExpect(status().isOk());
    assertThat(chunks(id)).isPositive();
    clearInvocations(knowledgeBaseIndexer);
    return id;
  }

  private ResultActions write(UserAccount caller, String title, String content) throws Exception {
    return callJson(post(ARTICLES), caller, article(title, "TUTORIAL", content));
  }

  private ResultActions edit(UserAccount caller, long id) throws Exception {
    return callJson(
        put(ARTICLES + "/" + id),
        caller,
        article("Push Portra 400 bản sửa", "TUTORIAL", CONTENT + " Bản sửa."));
  }

  private ResultActions submit(UserAccount caller, long id) throws Exception {
    return call(post(ARTICLES + "/" + id + "/knowledge-base-submission"), caller);
  }

  private ResultActions moderate(UserAccount caller, long id, String action) throws Exception {
    MockHttpServletRequestBuilder request = post(MODERATION + "/" + id + "/" + action);
    return action.equals("approve")
        ? callJson(request, caller, "{\"version\": " + version(id) + "}")
        : call(request, caller);
  }

  private ResultActions reject(UserAccount caller, long id, String reason) throws Exception {
    return callJson(
        post(MODERATION + "/" + id + "/reject"), caller, rejectBody(version(id), reason));
  }

  private static String rejectBody(long version, String reason) {
    return "{\"version\": %d, \"reason\": \"%s\"}".formatted(version, reason);
  }

  private ResultActions queue(UserAccount caller, String query) throws Exception {
    return fetch(MODERATION + query, caller);
  }

  private ResultActions search(String q, String category) throws Exception {
    var request = get(PUBLIC).queryParam("q", q);
    if (category != null) {
      request.queryParam("category", category);
    }
    return call(request, null).andExpect(status().isOk());
  }

  private void expectSubmissionInvalid(long id) throws Exception {
    submit(expert, id)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ARTICLE_KB_SUBMISSION_INVALID"));
  }

  /** {@code version} của bài đúng như Moderator nhận từ API hàng đợi. */
  private int queuedVersion(long id) throws Exception {
    List<Integer> versions =
        JsonPath.read(
            body(queue(moderator, "?size=100")), "$.content[?(@.id == " + id + ")].version");
    assertThat(versions).hasSize(1);
    return versions.getFirst();
  }

  private static void expectArticleEdited(ResultActions result) throws Exception {
    expectReviewInvalid(result);
    result.andExpect(jsonPath("$.detail").value(containsString("đã được tác giả sửa")));
  }

  private static void expectReviewInvalid(ResultActions result) throws Exception {
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ARTICLE_KB_REVIEW_INVALID"));
  }

  private static String article(String title, String category, String content) {
    return "{\"title\": \"%s\", \"category\": \"%s\", \"content\": \"%s\"}"
        .formatted(title, category, content);
  }

  private static float[] vector() {
    float[] vector = new float[1536];
    vector[0] = 1f;
    return vector;
  }

  private long chunks(long articleId) {
    return count(
        "SELECT count(*) FROM knowledge_base_chunks WHERE expert_article_id = ?", articleId);
  }

  /** {@code version} hiện tại; bài không tồn tại thì 0. */
  private long version(long articleId) {
    return count("SELECT coalesce(max(version), 0) FROM expert_articles WHERE id = ?", articleId);
  }

  private String kbStatus(long articleId) {
    return jdbcTemplate.queryForObject(
        "SELECT kb_status FROM expert_articles WHERE id = ?", String.class, articleId);
  }
}
