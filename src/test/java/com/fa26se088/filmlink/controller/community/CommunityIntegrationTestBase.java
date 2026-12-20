package com.fa26se088.filmlink.controller.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.utils.TestImages;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phần chung của integration test domain community trên DB thật (schema test): tài khoản, lab, đơn,
 * ảnh mẫu và dọn dữ liệu. {@link LlmClient} là mock (không gọi Internet).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class CommunityIntegrationTestBase {

  static final int MB = 1024 * 1024;

  private static final byte[] PNG = samplePng();

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbcTemplate;
  @Autowired StorageClient storageClient;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;

  @MockitoBean LlmClient llmClient;

  FilmLabFixture fixture;
  UserAccount photographer;
  UserAccount owner;
  long labId;

  private final List<Long> accountIds = new ArrayList<>();
  private final List<Long> labIds = new ArrayList<>();

  @BeforeEach
  void setUpCommunity() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    photographer = account(UserAccountRole.PHOTOGRAPHER);
    owner = account(UserAccountRole.FILM_LAB_OWNER);
    labId = lab(owner, "Community Lab");
  }

  @AfterEach
  void cleanUpCommunity() {
    Long[] ids = accountIds.toArray(Long[]::new);
    jdbcTemplate.update(
        "UPDATE forum_threads SET accepted_answer_id = NULL WHERE author_account_id = ANY (?)",
        (Object) ids);
    jdbcTemplate.update(
        "DELETE FROM forum_answers a USING forum_threads t WHERE t.id = a.forum_thread_id"
            + " AND t.author_account_id = ANY (?)",
        (Object) ids);
    jdbcTemplate.update(
        "DELETE FROM forum_threads WHERE author_account_id = ANY (?)", (Object) ids);
    for (Long accountId : accountIds) {
      deleteBlobs(
          "SELECT p.blob_key FROM lab_review_photos p JOIN lab_reviews r ON r.id = p.lab_review_id"
              + " WHERE r.author_account_id = ?",
          accountId);
      deleteBlobs(
          "SELECT i.blob_key FROM photo_feed_post_images i JOIN photo_feed_posts p"
              + " ON p.id = i.photo_feed_post_id WHERE p.author_account_id = ?",
          accountId);
      jdbcTemplate.update("DELETE FROM lab_reviews WHERE author_account_id = ?", accountId);
      jdbcTemplate.update("DELETE FROM photo_feed_comments WHERE author_account_id = ?", accountId);
      jdbcTemplate.update("DELETE FROM photo_feed_post_likes WHERE user_account_id = ?", accountId);
    }
    for (Long accountId : accountIds) {
      jdbcTemplate.update("DELETE FROM photo_feed_posts WHERE author_account_id = ?", accountId);
      jdbcTemplate.update("DELETE FROM ai_interactions WHERE user_account_id = ?", accountId);
      jdbcTemplate.update("DELETE FROM notifications WHERE user_account_id = ?", accountId);
    }
    for (Long id : labIds) {
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    accountIds.clear();
    labIds.clear();
    fixture.cleanUp();
  }

  private void deleteBlobs(String sql, Long accountId) {
    jdbcTemplate.queryForList(sql, String.class, accountId).forEach(storageClient::delete);
  }

  // ---------------------------------------------------------------- dữ liệu

  UserAccount account(UserAccountRole role) {
    UserAccount account = fixture.createAccount(role);
    accountIds.add(account.getId());
    return account;
  }

  long lab(UserAccount labOwner, String name) {
    long id = fixture.createLab(labOwner, name);
    labIds.add(id);
    return id;
  }

  /** Đơn của {@code customer} tại {@code filmLabId} ở trạng thái {@code status}. */
  long order(UserAccount customer, long filmLabId, String status) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders
            (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
             service_tier, film_handover_method, payment_method, estimated_total_vnd,
             expected_return_at, promised_return_at, machine_assignment_confirmed_at,
             delivered_at, closed_at, cancelled_at, cancellation_reason)
        SELECT ?, ?, ?, ?, s.status, 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000,
               now(), now(), now() - interval '5 days', now(), now(),
               CASE WHEN s.status = 'CANCELLED' THEN now() END,
               CASE WHEN s.status = 'CANCELLED' THEN 'Khách đổi ý' END
        FROM (SELECT CAST(? AS varchar) AS status) s
        RETURNING id
        """,
        Long.class,
        "IT" + UUID.randomUUID().toString().substring(0, 12),
        UUID.randomUUID(),
        customer.getId(),
        filmLabId,
        status);
  }

  static byte[] png() {
    return PNG;
  }

  private static byte[] samplePng() {
    try {
      return TestImages.encode(TestImages.corners(), "png");
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  static MockMultipartFile image(String part, byte[] content) {
    return new MockMultipartFile(part, "anh.png", "image/png", content);
  }

  static MockMultipartFile[] images(String part, int count) {
    MockMultipartFile[] files = new MockMultipartFile[count];
    for (int i = 0; i < count; i++) {
      files[i] = image(part, png());
    }
    return files;
  }

  static MockMultipartFile json(String body) {
    return new MockMultipartFile(
        "data", "", MediaType.APPLICATION_JSON_VALUE, body.getBytes(StandardCharsets.UTF_8));
  }

  /** Ảnh đã lưu phải không còn metadata và được xoay theo Orientation = 6. */
  void assertStrippedAndRotated(String blobKeySql, long parentId) throws IOException {
    byte[] stored =
        storageClient.download(jdbcTemplate.queryForObject(blobKeySql, String.class, parentId));
    assertThat(TestImages.exifOf(stored)).isNull();
    assertThat(TestImages.hasMetadata(stored)).isFalse();
    BufferedImage image = TestImages.decode(stored);
    assertThat(image.getWidth()).isEqualTo(32);
    assertThat(image.getHeight()).isEqualTo(64);
    assertThat(TestImages.corner(image, false, false)).isEqualTo(TestImages.BLUE);
    assertThat(TestImages.corner(image, true, false)).isEqualTo(TestImages.RED);
  }

  // ---------------------------------------------------------------- request

  /** {@code caller} null = không gửi token. */
  ResultActions call(MockHttpServletRequestBuilder request, UserAccount caller) throws Exception {
    if (caller != null) {
      request.header(HttpHeaders.AUTHORIZATION, bearer(caller));
    }
    return mockMvc.perform(request);
  }

  ResultActions callJson(MockHttpServletRequestBuilder request, UserAccount caller, String body)
      throws Exception {
    return call(request.contentType(MediaType.APPLICATION_JSON).content(body), caller);
  }

  ResultActions callMultipart(
      HttpMethod method, String path, UserAccount caller, String data, MockMultipartFile... files)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request = multipart(method, path);
    request.file(json(data));
    for (MockMultipartFile file : files) {
      request.file(file);
    }
    if (caller != null) {
      request.header(HttpHeaders.AUTHORIZATION, bearer(caller));
    }
    return mockMvc.perform(request);
  }

  ResultActions fetch(String path, UserAccount caller) throws Exception {
    return call(get(path), caller);
  }

  static String body(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  static long idOf(ResultActions result) throws Exception {
    return ((Number) JsonPath.read(body(result), "$.id")).longValue();
  }

  static List<Long> ids(ResultActions result) throws Exception {
    List<Number> ids = JsonPath.read(body(result), "$.content[*].id");
    return ids.stream().map(Number::longValue).toList();
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  // ---------------------------------------------------------------- kiểm DB

  long count(String sql, Object... args) {
    Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
    return value == null ? 0 : value;
  }

  long communityNotifications(UserAccount receiver) {
    return count(
        "SELECT count(*) FROM notifications WHERE user_account_id = ?"
            + " AND notification_type = 'COMMUNITY'",
        receiver.getId());
  }

  void assertAudited(String action, String targetType, long targetId, long times) {
    assertThat(
            count(
                "SELECT count(*) FROM audit_logs WHERE action = ? AND target_type = ?"
                    + " AND target_id = ?",
                action,
                targetType,
                targetId))
        .isEqualTo(times);
  }
}
