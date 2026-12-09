package com.fa26se088.filmlink.controller.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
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
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.ImageAnalysisRetryJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-11 (UC40, F-24, BR-67, BR-04, UH-08) trên DB thật (schema test): lab upload ảnh xem trước →
 * event → phân tích nền → Photographer xem / xác nhận / sửa gợi ý; AI lỗi → RETRYING → job → FAILED.
 *
 * <p>LLM luôn là mock. Bật lại {@code auto-analyze} (profile test tắt). Phân tích chạy trên luồng
 * nền, nên test chờ có giới hạn ({@link #awaitAnalyses}) trước khi kiểm và trước khi dọn dữ liệu.
 * Đơn dựng qua API như {@code ScanDeliveryIntegrationTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "filmlink.ai.image-analysis.auto-analyze=true")
class ImageAnalysisIntegrationTest {

  private static final String PATH = "/api/v1/ai/image-analyses";
  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final List<String> NEXT_STAGES =
      List.of("DEVELOPING", "WASHING", "DRYING", "SCANNING", "QC");
  private static final Duration WAIT = Duration.ofSeconds(20);

  private static final String PORTRA_JSON =
      "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":0.92,"
          + "\"styleTags\":[\"portrait\",\"warm-tone\",\"grainy\"],"
          + "\"description\":\"Chân dung ngoài trời, tông ấm.\"}";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ImageAnalysisRetryJob retryJob;

  @MockitoBean private LlmClient llmClient;
  @MockitoBean private NotificationService notificationService;
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;
  @MockitoSpyBean private ImageAnalysisService imageAnalysisService;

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
    labId = fixture.createLab(owner, "Lab Phân Tích");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    package135Id =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(package135Id, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
    when(fullResolutionLinkVerifier.verify(anyString())).thenReturn(LinkVerification.ok());
    when(llmClient.isAvailable()).thenReturn(true);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      String rollIds = "SELECT id FROM film_rolls WHERE service_order_id IN (" + orderIds + ")";
      String scanIds = "SELECT id FROM scan_files WHERE film_roll_id IN (" + rollIds + ")";
      String analysisIds = "SELECT id FROM image_analyses WHERE scan_file_id IN (" + scanIds + ")";
      jdbcTemplate.update(
          "DELETE FROM ai_interactions WHERE feature = 'IMAGE_ANALYSIS'"
              + " AND (request_payload ->> 'imageAnalysisId')::bigint IN ("
              + analysisIds
              + ")");
      jdbcTemplate.update("DELETE FROM image_analyses WHERE scan_file_id IN (" + scanIds + ")");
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
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Test case đã cam kết ---

  @Test
  @DisplayName(
      "TC-F24-01 cuộn có 3 ảnh xem trước: yêu cầu phân tích → 3 gợi ý COMPLETED; xác nhận tag →"
          + " confirmed_style_tags lưu, is_confirmed = true")
  void tcF2401_requestAndConfirm() throws Exception {
    llmReturns(PORTRA_JSON);
    Roll roll = deliveredRoll(3);
    awaitAnalyses(roll, row -> "COMPLETED".equals(row.get("status")));

    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"archiveRollId\":" + roll.archiveRollId() + "}"))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$", hasSize(3)));

    String list =
        getAnalyses(photographer, roll.archiveRollId())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(3)))
            .andExpect(jsonPath("$[0].scanFileId").value(roll.scanFileIds().get(0)))
            .andExpect(jsonPath("$[0].status").value("COMPLETED"))
            .andExpect(jsonPath("$[0].attemptCount").value(1))
            .andExpect(jsonPath("$[0].suggestedFilmStock.name").value("Kodak Portra 400"))
            .andExpect(jsonPath("$[0].styleTags", hasSize(3)))
            .andExpect(jsonPath("$[0].description").value("Chân dung ngoài trời, tông ấm."))
            .andExpect(jsonPath("$[0].confirmed").value(false))
            .andExpect(jsonPath("$[2].status").value("COMPLETED"))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    long analysisId = ((Number) JsonPath.read(list, "$[0].id")).longValue();

    confirm(photographer, analysisId, "{\"styleTags\":[\"portrait\",\"warm-tone\"]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmed").value(true))
        .andExpect(jsonPath("$.confirmedStyleTags[0]").value("portrait"))
        .andExpect(jsonPath("$.confirmedAt", notNullValue()))
        .andExpect(jsonPath("$.correctedFilmStock").value(nullValue()));

    Map<String, Object> row =
        jdbcTemplate.queryForMap("SELECT * FROM image_analyses WHERE id = ?", analysisId);
    assertThat(row.get("is_confirmed")).isEqualTo(true);
    assertThat(row.get("confirmed_by_account_id")).isEqualTo(photographer.getId());
    assertThat(row.get("confirmed_at")).isNotNull();
    assertThat(texts(row.get("confirmed_style_tags"))).containsExactly("portrait", "warm-tone");
    // style_tags giữ nguyên gợi ý thô của AI (phân biệt với tag người dùng giữ lại).
    assertThat(texts(row.get("style_tags"))).containsExactly("portrait", "warm-tone", "grainy");
    assertThat(row.get("corrected_film_stock_id")).isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM ai_interactions WHERE feature = 'IMAGE_ANALYSIS'"
                    + " AND status = 'SUCCEEDED' AND user_account_id IS NULL"
                    + " AND (request_payload ->> 'imageAnalysisId')::bigint = ?",
                Integer.class,
                analysisId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "TC-F24-02 gợi ý Portra 400, sửa thành Ektar 100 → corrected_film_stock_id, corrected_at,"
          + " corrected_by_account_id được lưu")
  void tcF2402_correctFilmStock() throws Exception {
    llmReturns(PORTRA_JSON);
    Roll roll = deliveredRoll(1);
    awaitAnalyses(roll, row -> "COMPLETED".equals(row.get("status")));
    long analysisId = analysisIdOf(roll.scanFileIds().get(0));
    long portraId = stockId("Portra 400");
    long ektarId = stockId("Ektar 100");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT predicted_film_stock_id FROM image_analyses WHERE id = ?",
                Long.class,
                analysisId))
        .isEqualTo(portraId);

    confirm(
            photographer,
            analysisId,
            "{\"styleTags\":[\"portrait\"],\"filmStockId\":" + ektarId + "}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.suggestedFilmStock.id").value(portraId))
        .andExpect(jsonPath("$.correctedFilmStock.id").value(ektarId))
        .andExpect(jsonPath("$.correctedFilmStock.name").value("Kodak Ektar 100"))
        .andExpect(jsonPath("$.correctedAt", notNullValue()));

    Map<String, Object> row =
        jdbcTemplate.queryForMap("SELECT * FROM image_analyses WHERE id = ?", analysisId);
    assertThat(row.get("corrected_film_stock_id")).isEqualTo(ektarId);
    assertThat(row.get("corrected_by_account_id")).isEqualTo(photographer.getId());
    assertThat(row.get("corrected_at")).isNotNull();
    assertThat(row.get("predicted_film_stock_id")).isEqualTo(portraId);

    // Xác nhận lại bằng đúng gợi ý → ghi đè, không còn bản sửa (giữ ck_image_analyses_correction).
    confirm(
            photographer,
            analysisId,
            "{\"styleTags\":[],\"filmStockId\":" + portraId + "}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.correctedFilmStock").value(nullValue()))
        .andExpect(jsonPath("$.confirmedStyleTags", hasSize(0)));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT corrected_at IS NULL FROM image_analyses WHERE id = ?",
                Boolean.class,
                analysisId))
        .isTrue();
  }

  @Test
  @DisplayName(
      "TC-F24-03 AI lỗi → RETRYING, chạy job tới quá giới hạn → FAILED; GET archive roll vẫn 200")
  void tcF2403_failureRetriesThenFails() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenThrow(new LlmClientException("HTTP 429 insufficient_quota"));
    Roll roll = deliveredRoll(2);
    awaitAnalyses(roll, row -> ((Number) row.get("attempt_count")).intValue() == 1);
    assertThat(statuses(roll)).containsOnly("RETRYING");

    retryJob.run();
    assertThat(statuses(roll)).containsOnly("RETRYING");
    retryJob.run();
    assertThat(statuses(roll)).containsOnly("FAILED");
    retryJob.run();

    getAnalyses(photographer, roll.archiveRollId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].status").value("FAILED"))
        .andExpect(jsonPath("$[0].attemptCount").value(3))
        .andExpect(jsonPath("$[0].styleTags", hasSize(0)))
        .andExpect(jsonPath("$[0].suggestedFilmStock").value(nullValue()));
    mockMvc
        .perform(
            get("/api/v1/me/archive/rolls/" + roll.archiveRollId())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.previews", hasSize(2)))
        .andExpect(jsonPath("$.previews[0].url", notNullValue()));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM ai_interactions WHERE feature = 'IMAGE_ANALYSIS'"
                    + " AND status = 'FAILED' AND (request_payload ->> 'imageAnalysisId')::bigint"
                    + " IN (SELECT id FROM image_analyses WHERE scan_file_id = ANY (?))",
                Integer.class,
                (Object) roll.scanFileIds().toArray(Long[]::new)))
        .isEqualTo(6);
  }

  // --- B1-11 ---

  @Test
  @DisplayName("B1-11 upload preview không bị chậm / lỗi khi AI lỗi (listener ném lỗi)")
  void upload_listenerThrows_uploadStillSucceeds() throws Exception {
    doThrow(new IllegalStateException("queue down"))
        .when(imageAnalysisService)
        .analyzeNewPreviews(anyList());
    long orderId = createOrderAtQc(photographer);
    long rollId = rollIds(orderId).get(0);

    uploadScans(orderId, rollId, 2).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));

    assertThat(scanIdsOfRoll(rollId)).hasSize(2);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM image_analyses WHERE scan_file_id IN"
                    + " (SELECT id FROM scan_files WHERE film_roll_id = ?)",
                Integer.class,
                rollId))
        .isZero();
  }

  @Test
  @DisplayName("B1-11 upload preview không chờ AI: LLM chậm 1,5 s và lỗi, upload vẫn trả ngay")
  void upload_slowFailingLlm_doesNotBlockUpload() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenAnswer(
            invocation -> {
              Thread.sleep(1_500);
              throw new LlmClientException("HTTP 503");
            });
    long orderId = createOrderAtQc(photographer);
    long rollId = rollIds(orderId).get(0);

    long start = System.nanoTime();
    uploadScans(orderId, rollId, 1).andExpect(status().isOk());
    long uploadMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(uploadMs).isLessThan(1_500);
    Roll roll = new Roll(0L, scanIdsOfRoll(rollId));
    awaitAnalyses(roll, row -> ((Number) row.get("attempt_count")).intValue() == 1);
    assertThat(statuses(roll)).containsOnly("RETRYING");
  }

  @Test
  @DisplayName("B1-11 confidence dưới ngưỡng → không có suggestedFilmStock, vẫn có style tag")
  void belowThreshold_noFilmStockSuggestion() throws Exception {
    llmReturns(
        "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":0.5,"
            + "\"styleTags\":[\"street\",\"night\"],\"description\":\"Phố đêm.\"}");
    Roll roll = deliveredRoll(1);
    awaitAnalyses(roll, row -> "COMPLETED".equals(row.get("status")));

    getAnalyses(photographer, roll.archiveRollId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].suggestedFilmStock").value(nullValue()))
        .andExpect(jsonPath("$[0].confidence").value(0.5))
        .andExpect(jsonPath("$[0].styleTags[0]").value("street"))
        .andExpect(jsonPath("$[0].styleTags[1]").value("night"));
  }

  @Test
  @DisplayName("B1-11 tên dòng phim lạ / tag ngoài bộ bị loại; xác nhận tag ngoài bộ → 400")
  void unknownStockAndTags_dropped() throws Exception {
    llmReturns(
        "{\"filmStock\":\"Agfa Vista 9999\",\"confidence\":0.99,"
            + "\"styleTags\":[\"selfie\",\"night\",\"NIGHT\"]}");
    Roll roll = deliveredRoll(1);
    awaitAnalyses(roll, row -> "COMPLETED".equals(row.get("status")));
    long analysisId = analysisIdOf(roll.scanFileIds().get(0));

    getAnalyses(photographer, roll.archiveRollId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].suggestedFilmStock").value(nullValue()))
        .andExpect(jsonPath("$[0].confidence").value(nullValue()))
        .andExpect(jsonPath("$[0].styleTags", hasSize(1)))
        .andExpect(jsonPath("$[0].styleTags[0]").value("night"));

    confirm(photographer, analysisId, "{\"styleTags\":[\"selfie\"]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    confirm(photographer, analysisId, "{\"styleTags\":[\"night\"],\"filmStockId\":999999999}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  @Test
  @DisplayName(
      "B1-11 Photographer khác xem / xác nhận → 404; xác nhận khi chưa COMPLETED → 409")
  void otherPhotographer_404_notReady_409() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenThrow(new LlmClientException("HTTP 500"));
    Roll roll = deliveredRoll(1);
    awaitAnalyses(roll, row -> ((Number) row.get("attempt_count")).intValue() == 1);
    long analysisId = analysisIdOf(roll.scanFileIds().get(0));
    UserAccount stranger = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);

    getAnalyses(stranger, roll.archiveRollId())
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_ROLL_NOT_FOUND"));
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(stranger))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"archiveRollId\":" + roll.archiveRollId() + "}"))
        .andExpect(status().isNotFound());
    confirm(stranger, analysisId, "{\"styleTags\":[]}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("AI_IMAGE_ANALYSIS_NOT_FOUND"));
    confirm(photographer, analysisId + 1_000_000, "{\"styleTags\":[]}")
        .andExpect(status().isNotFound());

    confirm(photographer, analysisId, "{\"styleTags\":[\"night\"]}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("AI_IMAGE_ANALYSIS_NOT_READY"));
    mockMvc
        .perform(
            get(PATH)
                .param("archiveRollId", String.valueOf(roll.archiveRollId()))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("B1-11 FAILED → Photographer yêu cầu phân tích lại → PENDING, đếm lại từ 0, rồi COMPLETED")
  void requestAgain_afterFailed_resetsAndCompletes() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenThrow(new LlmClientException("HTTP 500"));
    Roll roll = deliveredRoll(1);
    awaitAnalyses(roll, row -> ((Number) row.get("attempt_count")).intValue() == 1);
    retryJob.run();
    retryJob.run();
    assertThat(statuses(roll)).containsOnly("FAILED");

    llmReturns(PORTRA_JSON);
    mockMvc
        .perform(
            post(PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"archiveRollId\":" + roll.archiveRollId() + "}"))
        .andExpect(status().isAccepted());
    awaitAnalyses(roll, row -> "COMPLETED".equals(row.get("status")));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM image_analyses WHERE scan_file_id = ?",
                Integer.class,
                roll.scanFileIds().get(0)))
        .isEqualTo(1);
  }

  // --- helpers: phân tích ---

  private record Roll(long archiveRollId, List<Long> scanFileIds) {}

  private void llmReturns(String content) {
    doReturn(new ChatResult(content, "gpt-4o-mini", 950, 80))
        .when(llmClient)
        .chatWithImage(anyList(), any(), any());
  }

  /** Chờ (tối đa {@link #WAIT}) mọi ảnh của cuộn có dòng phân tích thoả điều kiện. */
  private void awaitAnalyses(Roll roll, Predicate<Map<String, Object>> condition)
      throws InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    List<Map<String, Object>> rows = List.of();
    while (System.nanoTime() < deadline) {
      rows =
          jdbcTemplate.queryForList(
              "SELECT status, attempt_count FROM image_analyses WHERE scan_file_id = ANY (?)",
              (Object) roll.scanFileIds().toArray(Long[]::new));
      if (rows.size() == roll.scanFileIds().size() && rows.stream().allMatch(condition)) {
        return;
      }
      Thread.sleep(50);
    }
    throw new AssertionError("Image analyses did not reach the expected state: " + rows);
  }

  private List<String> statuses(Roll roll) {
    return jdbcTemplate.queryForList(
        "SELECT status FROM image_analyses WHERE scan_file_id = ANY (?)",
        String.class,
        (Object) roll.scanFileIds().toArray(Long[]::new));
  }

  private long analysisIdOf(long scanFileId) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM image_analyses WHERE scan_file_id = ?", Long.class, scanFileId);
  }

  private long stockId(String name) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM film_stocks WHERE manufacturer = 'Kodak' AND stock_name = ?",
        Long.class,
        name);
  }

  private static List<String> texts(Object sqlArray) throws Exception {
    return Arrays.stream((Object[]) ((Array) sqlArray).getArray())
        .map(String::valueOf)
        .collect(Collectors.toList());
  }

  private ResultActions getAnalyses(UserAccount account, long archiveRollId) throws Exception {
    return mockMvc.perform(
        get(PATH)
            .param("archiveRollId", String.valueOf(archiveRollId))
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions confirm(UserAccount account, long analysisId, String body)
      throws Exception {
    return mockMvc.perform(
        put(PATH + "/" + analysisId + "/confirmation")
            .header(HttpHeaders.AUTHORIZATION, bearer(account))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  // --- helpers: dựng cuộn đã giao scan ---

  /** Đơn 1 cuộn tới QC, lab upload {@code previewCount} ảnh + link, giao scan. */
  private Roll deliveredRoll(int previewCount) throws Exception {
    long orderId = createOrderAtQc(photographer);
    long rollId = rollIds(orderId).get(0);
    uploadScans(orderId, rollId, previewCount).andExpect(status().isOk());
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
    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, rollId);
    return new Roll(archiveRollId, scanIdsOfRoll(rollId));
  }

  private ResultActions uploadScans(long orderId, long rollId, int count) throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/scans");
    for (int i = 0; i < count; i++) {
      request.file(
          new MockMultipartFile("files", "frame-" + i + ".jpg", "image/jpeg", jpeg(64, 48, i + 1)));
    }
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private long createOrderAtQc(UserAccount account) throws Exception {
    long orderId = createOrder(account);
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
    for (String stage : NEXT_STAGES) {
      mockMvc
          .perform(
              post(LAB_ORDERS_PATH + "/" + orderId + "/stages")
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"stage\":\"" + stage + "\"}"))
          .andExpect(status().isOk());
    }
    return orderId;
  }

  private long createOrder(UserAccount account) throws Exception {
    long scanOptionId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            package135Id);
    long goldId = stockId("Gold 200");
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
                    .header(HttpHeaders.AUTHORIZATION, bearer(account))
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
                .file(new MockMultipartFile("photos", "a.jpg", "image/jpeg", jpeg(8, 8, 0)))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private List<Long> scanIdsOfRoll(long rollId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM scan_files WHERE film_roll_id = ? ORDER BY frame_number",
        Long.class,
        rollId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private static byte[] jpeg(int width, int height, int seed) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    int color = (int) ((seed * 2_654_435_761L) & 0xFFFFFF) | 0x010101;
    for (int x = 0; x < width; x++) {
      image.setRGB(x, 0, color);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }
}
