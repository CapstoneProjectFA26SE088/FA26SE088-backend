package com.fa26se088.filmlink.controller.ai;

import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.checkerboard;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.gradient;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.uniform;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.config.CacheConfig;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC57, BR-30 trên DB thật (schema test): lab upload Preview Scan → chấm nền → lab xem cảnh báo.
 *
 * <p>Schema test tắt {@code SCAN_QUALITY_ENABLED} ({@code db/test-callback/afterMigrate.sql}); test
 * này bật lại ở {@code setUp} và tắt ở {@code cleanUp}. Chấm chạy trên luồng nền nên test chờ có
 * giới hạn trước khi kiểm và trước khi dọn dữ liệu.
 *
 * <p>{@code LlmClient} luôn là mock. LLM xác nhận lại tắt mặc định, test nào cần thì tự bật.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScanQualityIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final List<String> NEXT_STAGES =
      List.of("DEVELOPING", "WASHING", "DRYING", "SCANNING", "QC");
  private static final Duration WAIT = Duration.ofSeconds(20);

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private CacheManager cacheManager;

  @MockitoBean private NotificationService notificationService;
  @MockitoBean private LlmClient llmClient;
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long package135Id;
  private long format135Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    format135Id = fixture.catalogId("film_formats", "135");
    labId = fixture.createLab(owner, "Lab Chấm Scan");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    package135Id =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(package135Id, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
    when(fullResolutionLinkVerifier.verify(anyString())).thenReturn(LinkVerification.ok());
    setEnabled(true);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      String rollIds = "SELECT id FROM film_rolls WHERE service_order_id IN (" + orderIds + ")";
      String scanIds = "SELECT id FROM scan_files WHERE film_roll_id IN (" + rollIds + ")";
      jdbcTemplate.update(
          "DELETE FROM scan_quality_assessments WHERE scan_file_id IN (" + scanIds + ")");
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM scan_files WHERE film_roll_id IN (" + rollIds + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate.update("DELETE FROM scan_files WHERE film_roll_id IN (" + rollIds + ")");
      jdbcTemplate.update("DELETE FROM archive_rolls WHERE film_roll_id IN (" + rollIds + ")");
      jdbcTemplate
          .queryForList(
              "SELECT p.blob_key FROM film_handover_photos p"
                  + " JOIN film_handovers h ON h.id = p.film_handover_id"
                  + " WHERE h.service_order_id IN ("
                  + orderIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      transactionTemplate.executeWithoutResult(
          tx -> {
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " DISABLE TRIGGER processing_stage_records_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos DISABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers DISABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.update(
                "DELETE FROM processing_stage_records WHERE service_order_id IN ("
                    + orderIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM film_handover_photos WHERE film_handover_id IN"
                    + " (SELECT id FROM film_handovers WHERE service_order_id IN ("
                    + orderIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM film_handovers WHERE service_order_id IN (" + orderIds + ")");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers ENABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos ENABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " ENABLE TRIGGER processing_stage_records_append_only");
          });
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    jdbcTemplate.update("DELETE FROM ai_interactions WHERE feature = 'SCAN_QUALITY_ASSESSMENT'");
    labIds.clear();
    fixture.cleanUp();
    setEnabled(false);
    setLlmVerify(false);
    setParameter("SCAN_QUALITY_MEAN_LUMA_MIN", "60");
  }

  @Test
  @DisplayName(
      "UC57, BR-30: lab upload 3 ảnh → tự chấm nền, GET scan-quality đúng summary và frames; có cảnh"
          + " báo vẫn giao scan được")
  void upload_isAssessed_andWarningDoesNotBlockDelivery() throws Exception {
    long orderId = orderInProcessing();
    long rollId = rollIds(orderId).get(0);

    uploadScans(orderId, rollId, sharp(), dark(), jpeg(gradient(640, 427, 200, 255)))
        .andExpect(status().isOk());
    awaitAssessments(orderId, 3);

    getReport(owner, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.orderId").value(orderId))
        .andExpect(jsonPath("$.summary.totalPreviews").value(3))
        .andExpect(jsonPath("$.summary.assessed").value(3))
        .andExpect(jsonPath("$.summary.pending").value(0))
        .andExpect(jsonPath("$.summary.withWarning").value(2))
        .andExpect(jsonPath("$.summary.blurry").value(2))
        .andExpect(jsonPath("$.summary.underexposed").value(1))
        .andExpect(jsonPath("$.summary.overexposed").value(1))
        .andExpect(jsonPath("$.summary.lowResolution").value(1))
        .andExpect(jsonPath("$.summary.withWarningBeforeAi").value(2))
        .andExpect(jsonPath("$.summary.dismissedByAi").value(0))
        .andExpect(jsonPath("$.summary.unverified").value(2))
        .andExpect(jsonPath("$.rolls", hasSize(1)))
        .andExpect(jsonPath("$.rolls[0].filmRollId").value(rollId))
        .andExpect(jsonPath("$.rolls[0].frames", hasSize(3)))
        .andExpect(jsonPath("$.rolls[0].frames[0].frameNumber").value(1))
        .andExpect(jsonPath("$.rolls[0].frames[0].widthPx").value(1280))
        .andExpect(jsonPath("$.rolls[0].frames[0].heightPx").value(854))
        .andExpect(jsonPath("$.rolls[0].frames[0].status").value("ASSESSED"))
        .andExpect(jsonPath("$.rolls[0].frames[0].sharpnessScore", greaterThan(100.0)))
        .andExpect(jsonPath("$.rolls[0].frames[0].blurry").value(false))
        .andExpect(jsonPath("$.rolls[0].frames[0].exposure").value("CORRECT"))
        .andExpect(jsonPath("$.rolls[0].frames[0].resolutionSufficient").value(true))
        .andExpect(jsonPath("$.rolls[0].frames[0].warning").value(false))
        .andExpect(jsonPath("$.rolls[0].frames[0].assessedAt", notNullValue()))
        .andExpect(jsonPath("$.rolls[0].frames[0].lumaStdDev", greaterThan(12.0)))
        .andExpect(jsonPath("$.rolls[0].frames[0].lowDetail").value(false))
        .andExpect(jsonPath("$.rolls[0].frames[0].llmVerdict").value("NOT_APPLICABLE"))
        .andExpect(jsonPath("$.rolls[0].frames[0].effectiveWarning").value(false))
        .andExpect(jsonPath("$.rolls[0].frames[1].llmVerdict").value("UNVERIFIED"))
        .andExpect(jsonPath("$.rolls[0].frames[1].effectiveWarning").value(true))
        .andExpect(jsonPath("$.rolls[0].frames[1].exposure").value("UNDEREXPOSED"))
        .andExpect(jsonPath("$.rolls[0].frames[1].warning").value(true))
        .andExpect(jsonPath("$.rolls[0].frames[2].exposure").value("OVEREXPOSED"))
        .andExpect(jsonPath("$.rolls[0].frames[2].resolutionSufficient").value(false));
    assertThat(awaitBatchLog())
        .isEqualTo("SUCCEEDED|classic-cv-v1|null|3|3|2|0");

    deliverScans(orderId, rollId);
  }

  @Test
  @DisplayName("UC57, CR-14: đơn của lab khác / không tồn tại → 404 ORDER_NOT_FOUND như GET đơn")
  void otherLab_404() throws Exception {
    long orderId = orderInProcessing();
    UserAccount otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    labIds.add(fixture.createLab(otherOwner, "Lab Khác"));

    mockMvc
        .perform(
            get(LAB_ORDERS_PATH + "/" + orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(otherOwner)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    getReport(otherOwner, orderId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    requestAssessments(otherOwner, orderId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    getReport(owner, Long.MAX_VALUE)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
  }

  @Test
  @DisplayName("UC57: Photographer chủ đơn → 403 ở cả hai endpoint")
  void photographer_403() throws Exception {
    long orderId = createOrder();

    getReport(photographer, orderId).andExpect(status().isForbidden());
    requestAssessments(photographer, orderId).andExpect(status().isForbidden());
  }

  @Test
  @DisplayName(
      "UC57: tính năng tắt → upload không chấm, ảnh PENDING, POST trả 409; bật lại → POST 202 chấm"
          + " đủ, gọi lần nữa queued = 0")
  void disabled_thenEnabled() throws Exception {
    setEnabled(false);
    long orderId = orderInProcessing();
    long rollId = rollIds(orderId).get(0);
    uploadScans(orderId, rollId, sharp(), sharp()).andExpect(status().isOk());

    getReport(owner, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.totalPreviews").value(2))
        .andExpect(jsonPath("$.summary.pending").value(2))
        .andExpect(jsonPath("$.summary.withWarning").value(0))
        .andExpect(jsonPath("$.rolls[0].frames[0].status").value("PENDING"))
        .andExpect(jsonPath("$.rolls[0].frames[0].sharpnessScore").value(nullValue()))
        .andExpect(jsonPath("$.rolls[0].frames[0].warning").value(nullValue()));
    requestAssessments(owner, orderId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SCAN_QUALITY_DISABLED"));
    assertThat(assessmentCount(orderId)).isZero();

    setEnabled(true);
    requestAssessments(owner, orderId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.queued").value(2));
    awaitAssessments(orderId, 2);
    requestAssessments(owner, orderId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.queued").value(0));
  }

  @Test
  @DisplayName(
      "UC57, BR-30: LLM DISMISSED ảnh tối → effectiveWarning = false, dismissedByAi = 1, cảnh báo của"
          + " thuật toán giữ nguyên")
  void llmDismisses() throws Exception {
    setLlmVerify(true);
    llmAnswers("DISMISSED", "Ảnh cố tình chụp tối.");
    long orderId = orderInProcessing();
    uploadScans(orderId, rollIds(orderId).get(0), sharp(), dark()).andExpect(status().isOk());
    awaitVerdicts(orderId, "DISMISSED", 1);

    getReport(owner, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.withWarning").value(0))
        .andExpect(jsonPath("$.summary.withWarningBeforeAi").value(1))
        .andExpect(jsonPath("$.summary.dismissedByAi").value(1))
        .andExpect(jsonPath("$.summary.unverified").value(0))
        .andExpect(jsonPath("$.summary.underexposed").value(1))
        .andExpect(jsonPath("$.rolls[0].frames[0].llmVerdict").value("NOT_APPLICABLE"))
        .andExpect(jsonPath("$.rolls[0].frames[1].warning").value(true))
        .andExpect(jsonPath("$.rolls[0].frames[1].effectiveWarning").value(false))
        .andExpect(jsonPath("$.rolls[0].frames[1].llmReason").value("Ảnh cố tình chụp tối."));
    verify(llmClient).chatWithImage(anyList(), any(), any());
    assertThat(llmInteractions()).containsExactly("SUCCEEDED|gpt-test|DISMISSED|500|40");
  }

  @Test
  @DisplayName(
      "UC57, UH-08: LLM lỗi → UNVERIFIED và vẫn cảnh báo; LLM hoạt động lại → POST xác nhận lại,"
          + " queued = 1 rồi 0")
  void llmFails_thenVerifiedAgain() throws Exception {
    setLlmVerify(true);
    when(llmClient.isAvailable()).thenReturn(true);
    doThrow(new LlmClientException("HTTP 500"))
        .when(llmClient)
        .chatWithImage(anyList(), any(), any());
    long orderId = orderInProcessing();
    uploadScans(orderId, rollIds(orderId).get(0), sharp(), dark()).andExpect(status().isOk());
    awaitBatchLog();

    getReport(owner, orderId)
        .andExpect(jsonPath("$.summary.withWarning").value(1))
        .andExpect(jsonPath("$.summary.unverified").value(1))
        .andExpect(jsonPath("$.rolls[0].frames[1].llmVerdict").value("UNVERIFIED"))
        .andExpect(jsonPath("$.rolls[0].frames[1].llmReason").value("Không gọi được dịch vụ AI"))
        .andExpect(jsonPath("$.rolls[0].frames[1].effectiveWarning").value(true));

    llmAnswers("CONFIRMED", "Ảnh thiếu sáng, nên scan lại.");
    requestAssessments(owner, orderId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.queued").value(1));
    awaitVerdicts(orderId, "CONFIRMED", 1);
    getReport(owner, orderId)
        .andExpect(jsonPath("$.summary.withWarning").value(1))
        .andExpect(jsonPath("$.summary.unverified").value(0))
        .andExpect(
            jsonPath("$.rolls[0].frames[1].llmReason").value("Ảnh thiếu sáng, nên scan lại."));
    requestAssessments(owner, orderId)
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.queued").value(0));
    assertThat(llmInteractions())
        .containsExactly("FAILED|null|UNVERIFIED|null|null", "SUCCEEDED|gpt-test|CONFIRMED|500|40");
  }

  @Test
  @DisplayName("UC57: hết hạn mức ngày → không gọi LLM, UNVERIFIED kèm lý do, vẫn cảnh báo")
  void llmDailyLimitReached() throws Exception {
    setLlmVerify(true);
    llmAnswers("DISMISSED", "x");
    setParameter("SCAN_QUALITY_LLM_DAILY_LIMIT", "0");
    try {
      long orderId = orderInProcessing();
      uploadScans(orderId, rollIds(orderId).get(0), dark()).andExpect(status().isOk());
      awaitBatchLog();

      getReport(owner, orderId)
          .andExpect(jsonPath("$.rolls[0].frames[0].llmVerdict").value("UNVERIFIED"))
          .andExpect(
              jsonPath("$.rolls[0].frames[0].llmReason")
                  .value("Đã hết hạn mức xác nhận AI trong ngày"))
          .andExpect(jsonPath("$.rolls[0].frames[0].effectiveWarning").value(true));
      verify(llmClient, never()).chatWithImage(anyList(), any(), any());
    } finally {
      setParameter("SCAN_QUALITY_LLM_DAILY_LIMIT", "300");
    }
  }

  @Test
  @DisplayName("UC57, UC54: Admin đặt MEAN_LUMA_MIN ≥ MEAN_LUMA_MAX → bị từ chối, giá trị giữ nguyên")
  void admin_meanLumaMinNotBelowMax() throws Exception {
    UserAccount admin = fixture.createAccount(UserAccountRole.ADMIN);
    Integer version =
        jdbcTemplate.queryForObject(
            "SELECT version FROM system_parameters WHERE param_key = 'SCAN_QUALITY_MEAN_LUMA_MIN'",
            Integer.class);
    mockMvc
        .perform(
            put("/api/v1/admin/system-parameters/SCAN_QUALITY_MEAN_LUMA_MIN")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"205\",\"version\":" + version + "}"))
        .andExpect(status().is4xxClientError())
        .andExpect(jsonPath("$.errorCode").value("SYSTEM_PARAMETER_INVALID_VALUE"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT param_value FROM system_parameters"
                    + " WHERE param_key = 'SCAN_QUALITY_MEAN_LUMA_MIN'",
                String.class))
        .isEqualTo("60");
  }

  // --- helpers ---

  private void llmAnswers(String verdict, String reason) {
    when(llmClient.isAvailable()).thenReturn(true);
    doReturn(
            new ChatResult(
                "{\"verdict\":\"" + verdict + "\",\"reason\":\"" + reason + "\"}",
                "gpt-test",
                500,
                40))
        .when(llmClient)
        .chatWithImage(anyList(), any(), any());
  }

  private void awaitVerdicts(long orderId, String verdict, int expected)
      throws InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (jdbcTemplate.queryForObject(
            "SELECT count(*) FROM scan_quality_assessments a"
                + " JOIN scan_files s ON s.id = a.scan_file_id"
                + " JOIN film_rolls r ON r.id = s.film_roll_id"
                + " WHERE r.service_order_id = ? AND a.llm_verdict = ?",
            Integer.class,
            orderId,
            verdict)
        < expected) {
      assertThat(System.nanoTime()).as("LLM verdict timed out").isLessThan(deadline);
      Thread.sleep(50);
    }
  }

  /** Dòng ai_interactions của từng lần gọi LLM: status|model|verdict|token vào|token ra. */
  private List<String> llmInteractions() {
    return jdbcTemplate.queryForList(
        "SELECT concat_ws('|', status, coalesce(model_name, 'null'), response_payload ->> 'verdict',"
            + " coalesce(prompt_tokens::text, 'null'), coalesce(completion_tokens::text, 'null'))"
            + " FROM ai_interactions WHERE feature = 'SCAN_QUALITY_ASSESSMENT'"
            + " AND jsonb_exists(request_payload, 'scanFileId') ORDER BY id",
        String.class);
  }

  private void setLlmVerify(boolean enabled) {
    setParameter("SCAN_QUALITY_LLM_VERIFY_ENABLED", enabled ? "1" : "0");
  }

  /** Đổi tham số thẳng trong DB rồi xoá cache tham số của context này. */
  private void setParameter(String key, String value) {
    jdbcTemplate.update(
        "UPDATE system_parameters SET param_value = ? WHERE param_key = ?", value, key);
    cacheManager.getCache(CacheConfig.CACHE_SYSTEM_PARAMETERS).clear();
  }

  private void setEnabled(boolean enabled) {
    setParameter("SCAN_QUALITY_ENABLED", enabled ? "1" : "0");
  }

  private ResultActions getReport(UserAccount account, long orderId) throws Exception {
    return mockMvc.perform(
        get(LAB_ORDERS_PATH + "/" + orderId + "/scan-quality")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions requestAssessments(UserAccount account, long orderId) throws Exception {
    return mockMvc.perform(
        post(LAB_ORDERS_PATH + "/" + orderId + "/scan-quality/assessments")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private int assessmentCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM scan_quality_assessments a JOIN scan_files s ON s.id = a.scan_file_id"
            + " JOIN film_rolls r ON r.id = s.film_roll_id WHERE r.service_order_id = ?",
        Integer.class,
        orderId);
  }

  private void awaitAssessments(long orderId, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (assessmentCount(orderId) < expected) {
      assertThat(System.nanoTime()).as("scan quality timed out").isLessThan(deadline);
      Thread.sleep(50);
    }
  }

  /** Dòng ai_interactions của lô: status|model|user|scanFileCount|assessed|withWarning|failed. */
  private String awaitBatchLog() throws InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (true) {
      List<String> rows =
          jdbcTemplate.queryForList(
              "SELECT concat_ws('|', status, model_name, coalesce(user_account_id::text, 'null'),"
                  + " request_payload ->> 'scanFileCount', response_payload ->> 'assessed',"
                  + " response_payload ->> 'withWarning', response_payload ->> 'failed')"
                  + " FROM ai_interactions WHERE feature = 'SCAN_QUALITY_ASSESSMENT'"
                  + " AND model_name = 'classic-cv-v1'",
              String.class);
      if (!rows.isEmpty()) {
        assertThat(rows).hasSize(1);
        return rows.get(0);
      }
      assertThat(System.nanoTime()).as("batch log timed out").isLessThan(deadline);
      Thread.sleep(50);
    }
  }

  private ResultActions uploadScans(long orderId, long rollId, byte[]... images) throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/scans");
    for (byte[] image : images) {
      request.file(new MockMultipartFile("files", "frame.jpg", "image/jpeg", image));
    }
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private void deliverScans(long orderId, long rollId) throws Exception {
    for (String stage : NEXT_STAGES) {
      mockMvc
          .perform(
              post(LAB_ORDERS_PATH + "/" + orderId + "/stages")
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"stage\":\"" + stage + "\"}"))
          .andExpect(status().isOk());
    }
    mockMvc
        .perform(
            put(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/full-resolution-link")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"https://drive.example.com/roll-" + rollId + "\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/scan-delivery")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private long orderInProcessing() throws Exception {
    long orderId = createOrder();
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId);
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    return orderId;
  }

  private long createOrder() throws Exception {
    long scanOptionId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            package135Id);
    long goldId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM film_stocks WHERE manufacturer = 'Kodak' AND stock_name = 'Gold 200'",
            Long.class);
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB","rolls":[
          {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,
           "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}]}
        """
            .formatted(UUID.randomUUID(), labId, goldId, format135Id, package135Id, scanOptionId);
    String response =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private void receiveAll(long orderId) throws Exception {
    String items =
        String.join(
            ",",
            rollIds(orderId).stream()
                .map(id -> "{\"filmRollId\":" + id + ",\"received\":true}")
                .toList());
    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
                .file(
                    new MockMultipartFile(
                        "data",
                        "",
                        MediaType.APPLICATION_JSON_VALUE,
                        ("{\"rolls\":[" + items + "]}").getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("photos", "a.jpg", "image/jpeg", jpeg(uniform(8, 8, 128))))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private static byte[] sharp() {
    return jpeg(checkerboard(1280, 854, 32, 60, 200));
  }

  /** Ảnh tối, chuyển sáng đều: bị gắn cả cờ mờ lẫn thiếu sáng. */
  private static byte[] dark() {
    return jpeg(gradient(1280, 854, 0, 60));
  }

  private static byte[] jpeg(BufferedImage image) {
    return ImageCodec.encodeJpeg(image, 0.9);
  }
}
