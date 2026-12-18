package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** UC09, UC10 trên DB thật: Photographer nộp hồ sơ Expert, Admin duyệt / từ chối. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExpertApplicationIntegrationTest {

  private static final String APPLICATIONS = "/api/v1/expert-applications";
  private static final String MINE = "/api/v1/me/expert-application";
  private static final String ADMIN = "/api/v1/admin/expert-applications";
  private static final String EXPERIENCE =
      "Chụp phim 35mm và 120 hơn tám năm, từng mở lớp hướng dẫn tráng.";
  private static final String REASON = "Portfolio chưa đủ ảnh chụp phim.";

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private LlmClient llmClient;

  private final List<Long> accountIds = new ArrayList<>();
  private final List<Long> labIds = new ArrayList<>();
  private FilmLabFixture fixture;
  private UserAccount photographer;
  private UserAccount admin;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    photographer = account(UserAccountRole.PHOTOGRAPHER);
    admin = account(UserAccountRole.ADMIN);
  }

  @AfterEach
  void cleanUp() {
    for (Long labId : labIds) {
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    }
    for (Long id : accountIds) {
      jdbcTemplate.update(
          "DELETE FROM expert_upgrade_applications WHERE applicant_account_id = ?", id);
      jdbcTemplate.update("DELETE FROM expert_articles WHERE author_account_id = ?", id);
      jdbcTemplate.update("DELETE FROM notifications WHERE user_account_id = ?", id);
    }
    labIds.clear();
    accountIds.clear();
    fixture.cleanUp();
  }

  // ---------------------------------------------------------------- UC09

  @Test
  @DisplayName("UC09 nộp hồ sơ hợp lệ -> 201 PENDING_REVIEW, xem lại được ở /me")
  void submit_valid() throws Exception {
    call(get(MINE), photographer)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

    submit(photographer, EXPERIENCE, " https://a.example.com/film ", "HTTP://b.example.com")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
        .andExpect(jsonPath("$.portfolioUrls[0]").value("https://a.example.com/film"))
        .andExpect(jsonPath("$.portfolioUrls[1]").value("HTTP://b.example.com"))
        .andExpect(jsonPath("$.experienceSummary").value(EXPERIENCE))
        .andExpect(jsonPath("$.applicant").doesNotExist());

    call(get(MINE), photographer)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.portfolioUrls.length()").value(2))
        .andExpect(jsonPath("$.applicant").doesNotExist());
  }

  @Test
  @DisplayName("UC09 đang có hồ sơ chờ mà nộp tiếp -> 409 EXPERT_APPLICATION_PENDING_EXISTS")
  void submit_whilePending() throws Exception {
    pending(photographer);

    submitValid(photographer)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("EXPERT_APPLICATION_PENDING_EXISTS"));
  }

  @Test
  @DisplayName("UC09, BR-02 Expert nộp hồ sơ -> 409 EXPERT_ALREADY_GRANTED; role khác -> 403")
  void submit_wrongRole() throws Exception {
    submitValid(account(UserAccountRole.PHOTOGRAPHY_EXPERT))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("EXPERT_ALREADY_GRANTED"));
    for (UserAccountRole role :
        List.of(UserAccountRole.FILM_LAB_OWNER, UserAccountRole.MODERATOR, UserAccountRole.ADMIN)) {
      submitValid(account(role)).andExpect(status().isForbidden());
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ftp://example.com/a", "javascript:alert(1)", "example.com", "https://", "http:/x",
        "https://example.com/a b", ""
      })
  @DisplayName("UC09 link không phải http/https hợp lệ -> 400")
  void submit_invalidUrl(String url) throws Exception {
    expectInvalidField(submit(photographer, EXPERIENCE, "https://ok.example.com", url));
  }

  @Test
  @DisplayName("UC09 không có link, hơn 3 link hoặc tổng quá 500 ký tự -> 400")
  void submit_invalidUrlCount() throws Exception {
    String url = "https://example.com/";
    expectInvalidField(submit(photographer, EXPERIENCE));
    expectInvalidField(submit(photographer, EXPERIENCE, url, url, url, url));
    expectInvalidField(
        submit(photographer, EXPERIENCE, url + "a".repeat(240), url + "b".repeat(240)));
    submit(photographer, EXPERIENCE, url + "a".repeat(230), url + "b".repeat(229))
        .andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UC09 mô tả dưới 50 ký tự (kể cả đệm khoảng trắng) hoặc quá 2000 -> 400")
  void submit_invalidExperience() throws Exception {
    for (String experience :
        List.of("a".repeat(49), "a".repeat(49) + "     ", "a".repeat(2001))) {
      submit(photographer, experience, "https://example.com")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("experienceSummary"));
    }
  }

  // ---------------------------------------------------------------- UC10

  @Test
  @DisplayName("UC10, BR-02 duyệt -> role PHOTOGRAPHY_EXPERT, viết được bài, có thông báo và audit")
  void approve_grantsExpertRole() throws Exception {
    long id = pending(photographer);
    writeArticle(photographer).andExpect(status().isForbidden());

    call(post(ADMIN + "/" + id + "/approve"), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"))
        .andExpect(jsonPath("$.reviewedAt").isNotEmpty())
        .andExpect(jsonPath("$.applicant.accountId").value(photographer.getId()));

    UserAccount expert = userAccountRepository.findById(photographer.getId()).orElseThrow();
    assertThat(expert.getRole()).isEqualTo(UserAccountRole.PHOTOGRAPHY_EXPERT);
    writeArticle(expert).andExpect(status().isCreated());
    assertThat(reviewNotifications()).isEqualTo(1);
    assertThat(audits("EXPERT_APPLICATION_APPROVED", id)).isEqualTo(1);
    submitValid(expert)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("EXPERT_ALREADY_GRANTED"));
  }

  @Test
  @DisplayName("UC10 từ chối -> người nộp thấy lý do, role không đổi, nộp được hồ sơ mới")
  void reject_allowsNewApplication() throws Exception {
    long id = pending(photographer);

    reject(admin, id, REASON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));

    call(get(MINE), photographer)
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.rejectionReason").value(REASON));
    assertThat(userAccountRepository.findById(photographer.getId()).orElseThrow().getRole())
        .isEqualTo(UserAccountRole.PHOTOGRAPHER);
    assertThat(reviewNotifications()).isEqualTo(1);
    assertThat(audits("EXPERT_APPLICATION_REJECTED", id)).isEqualTo(1);

    long next = pending(photographer);
    call(get(MINE), photographer)
        .andExpect(jsonPath("$.id").value(next))
        .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
  }

  @Test
  @DisplayName("UC10 từ chối thiếu lý do hoặc lý do dưới 10 ký tự -> 400")
  void reject_invalidReason() throws Exception {
    long id = pending(photographer);

    callJson(post(ADMIN + "/" + id + "/reject"), admin, "{}").andExpect(status().isBadRequest());
    for (String reason : List.of("", "ngắn", "ngắn          ")) {
      reject(admin, id, reason)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }
    call(get(MINE), photographer).andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
  }

  @Test
  @DisplayName("UC10 quyết định lần hai -> 409 EXPERT_APPLICATION_ALREADY_DECIDED")
  void decideTwice() throws Exception {
    long id = pending(photographer);
    reject(admin, id, REASON).andExpect(status().isOk());

    expectAlreadyDecided(call(post(ADMIN + "/" + id + "/approve"), admin));
    expectAlreadyDecided(reject(admin, id, REASON));
    assertThat(reviewNotifications()).isEqualTo(1);
  }

  /**
   * Admin thứ hai đọc hồ sơ khi còn PENDING_REVIEW, rồi Admin thứ nhất commit trước: câu UPDATE của
   * người sau sai {@code version}.
   */
  @Test
  @DisplayName("UC10 hai Admin quyết định cùng lúc -> người sau nhận 409, role không đổi")
  void decideConcurrently() throws Exception {
    long id = pending(photographer);

    CompletableFuture<ResultActions> second =
        transactionTemplate.execute(
            tx -> {
              jdbcTemplate.update(
                  "UPDATE expert_upgrade_applications SET status = 'REJECTED',"
                      + " rejection_reason = ?, reviewed_at = now(), version = version + 1"
                      + " WHERE id = ?",
                  REASON,
                  id);
              CompletableFuture<ResultActions> future =
                  CompletableFuture.supplyAsync(() -> approveUnchecked(id));
              awaitBlockedUpdate();
              return future;
            });

    expectAlreadyDecided(second.get(10, TimeUnit.SECONDS));
    assertThat(userAccountRepository.findById(photographer.getId()).orElseThrow().getRole())
        .isEqualTo(UserAccountRole.PHOTOGRAPHER);
    assertThat(audits("EXPERT_APPLICATION_APPROVED", id)).isZero();
    assertThat(reviewNotifications()).isZero();
  }

  @Test
  @DisplayName("UC10 hàng đợi mặc định PENDING_REVIEW, cũ nhất trước; chi tiết có số đơn CLOSED")
  void adminQueueAndDetail() throws Exception {
    UserAccount other = account(UserAccountRole.PHOTOGRAPHER);
    long first = pending(photographer);
    long second = pending(other);
    UserAccount owner = account(UserAccountRole.FILM_LAB_OWNER);
    long labId = fixture.createLab(owner, "Expert Lab");
    labIds.add(labId);
    order(photographer, labId, "CLOSED");
    order(photographer, labId, "CLOSED");
    order(photographer, labId, "DELIVERED");

    assertThat(ids(call(get(ADMIN + "?size=100"), admin).andExpect(status().isOk())))
        .containsSubsequence(first, second);
    call(get(ADMIN + "/" + first), admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.displayName").value(photographer.getFullName()))
        .andExpect(jsonPath("$.applicant.email").value(photographer.getEmail()))
        .andExpect(jsonPath("$.applicant.accountCreatedAt").isNotEmpty())
        .andExpect(jsonPath("$.applicant.closedOrderCount").value(2));
    call(get(ADMIN + "/" + second), admin)
        .andExpect(jsonPath("$.applicant.closedOrderCount").value(0));

    reject(admin, first, REASON).andExpect(status().isOk());
    assertThat(ids(call(get(ADMIN + "?size=100"), admin))).contains(second).doesNotContain(first);
    assertThat(ids(call(get(ADMIN + "?status=REJECTED&size=100"), admin))).contains(first);
    call(get(ADMIN + "/" + Long.MAX_VALUE), admin).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("UC10 Photographer, Expert, Moderator gọi API Admin -> 403")
  void admin_forbiddenForOthers() throws Exception {
    long id = pending(photographer);
    for (UserAccount caller :
        List.of(
            photographer,
            account(UserAccountRole.PHOTOGRAPHY_EXPERT),
            account(UserAccountRole.MODERATOR))) {
      call(get(ADMIN), caller).andExpect(status().isForbidden());
      call(get(ADMIN + "/" + id), caller).andExpect(status().isForbidden());
      call(post(ADMIN + "/" + id + "/approve"), caller).andExpect(status().isForbidden());
      reject(caller, id, REASON).andExpect(status().isForbidden());
    }
  }

  // ---------------------------------------------------------------- hỗ trợ

  private UserAccount account(UserAccountRole role) {
    UserAccount account = fixture.createAccount(role);
    accountIds.add(account.getId());
    return account;
  }

  private void order(UserAccount customer, long labId, String status) {
    jdbcTemplate.update(
        """
        INSERT INTO service_orders
            (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
             service_tier, film_handover_method, payment_method, estimated_total_vnd,
             expected_return_at, promised_return_at, machine_assignment_confirmed_at,
             delivered_at, closed_at)
        VALUES (?, ?, ?, ?, ?, 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000,
                now(), now(), now() - interval '5 days', now(), now())
        """,
        "IT" + UUID.randomUUID().toString().substring(0, 12),
        UUID.randomUUID(),
        customer.getId(),
        labId,
        status);
  }

  private long pending(UserAccount applicant) throws Exception {
    String body =
        submitValid(applicant)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private ResultActions submitValid(UserAccount caller) throws Exception {
    return submit(caller, EXPERIENCE, "https://example.com/portfolio");
  }

  private ResultActions submit(UserAccount caller, String experience, String... urls)
      throws Exception {
    String urlArray =
        Stream.of(urls).map(url -> "\"" + url + "\"").collect(Collectors.joining(", ", "[", "]"));
    return callJson(
        post(APPLICATIONS),
        caller,
        "{\"portfolioUrls\": " + urlArray + ", \"experienceSummary\": \"" + experience + "\"}");
  }

  private ResultActions reject(UserAccount caller, long id, String reason) throws Exception {
    return callJson(
        post(ADMIN + "/" + id + "/reject"), caller, "{\"reason\": \"" + reason + "\"}");
  }

  private ResultActions writeArticle(UserAccount caller) throws Exception {
    return callJson(
        post("/api/v1/expert-articles"),
        caller,
        "{\"title\": \"Bài đầu tiên của Expert\", \"category\": \"TUTORIAL\", \"content\": \""
            + "a".repeat(100)
            + "\"}");
  }

  private ResultActions approveUnchecked(long id) {
    try {
      return call(post(ADMIN + "/" + id + "/approve"), admin);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** Chờ câu UPDATE của request kia bị chặn bởi khoá dòng mà transaction hiện tại đang giữ. */
  private void awaitBlockedUpdate() {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < deadline) {
      Integer blocked =
          jdbcTemplate.queryForObject(
              "SELECT count(*) FROM pg_stat_activity"
                  + " WHERE pg_backend_pid() = ANY (pg_blocking_pids(pid))",
              Integer.class);
      if (blocked != null && blocked > 0) {
        return;
      }
      Thread.onSpinWait();
    }
    throw new AssertionError("Request thứ hai không bị chặn bởi khoá dòng");
  }

  private ResultActions callJson(
      MockHttpServletRequestBuilder request, UserAccount caller, String body) throws Exception {
    return call(request.contentType(MediaType.APPLICATION_JSON).content(body), caller);
  }

  private ResultActions call(MockHttpServletRequestBuilder request, UserAccount caller)
      throws Exception {
    return mockMvc.perform(
        request.header(
            HttpHeaders.AUTHORIZATION,
            "Bearer "
                + jwtTokenProvider.generateAccessToken(
                    caller.getId(), caller.getEmail(), caller.getRole())));
  }

  private static void expectInvalidField(ResultActions result) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("portfolioUrls"));
  }

  private static void expectAlreadyDecided(ResultActions result) throws Exception {
    result
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("EXPERT_APPLICATION_ALREADY_DECIDED"));
  }

  private static List<Long> ids(ResultActions result) throws Exception {
    List<Number> ids =
        JsonPath.read(
            result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8),
            "$.content[*].id");
    return ids.stream().map(Number::longValue).toList();
  }

  private long reviewNotifications() {
    return count(
        "SELECT count(*) FROM notifications WHERE user_account_id = ?"
            + " AND notification_type = 'APPLICATION_REVIEW'",
        photographer.getId());
  }

  private long audits(String action, long applicationId) {
    return count(
        "SELECT count(*) FROM audit_logs WHERE action = ? AND target_id = ?"
            + " AND target_type = 'EXPERT_UPGRADE_APPLICATION'",
        action,
        applicationId);
  }

  private long count(String sql, Object... args) {
    Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
    return value == null ? 0 : value;
  }
}
