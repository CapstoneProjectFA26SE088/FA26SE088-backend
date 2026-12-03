package com.fa26se088.filmlink.controller.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-09 (UC77, F-26, BR-71, BR-63, BR-67): AI đề xuất profile scan + in, profile mặc định của lab,
 * chép profile vào cuộn / dòng in khi tạo đơn, trên DB thật (schema test).
 *
 * <p>{@link LlmClient} là mock (không gọi Internet). Timeout LLM đặt 300 ms để ca quá giờ chạy
 * nhanh. Dữ liệu đơn: 2 cuộn C-41 35 mm gói 60.000 + scan L 50.000, 1 dòng in 4R × 10 cho cả đơn
 * (bậc 1 → 5.000), PAY_AT_LAB, tự mang phim.
 */
@SpringBootTest(properties = "filmlink.ai.profile.timeout=300ms")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScanPrintProfileIntegrationTest {

  private static final String PROFILE_PATH = "/api/v1/ai/scan-print-profiles";
  private static final String DEFAULT_PROFILE_PATH = "/api/v1/film-labs/me/default-profile";
  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final String LAB_NAME = "Lab Ảnh A";
  private static final String DESCRIPTION = "warm, soft contrast, matte print";

  private static final String AI_JSON =
      """
      {"relevant": true,
       "scan": {"temperature":30,"tint":-5,"saturation":-10,"contrast":-20,"density":0.3},
       "print": {"brightness":5,"cyan":0,"magenta":0,"yellow":10,"paperSurface":"MATTE"},
       "explanations": {"temperature":"Tăng nhiệt độ màu cho ảnh ấm.",
                        "tint":"Giảm nhẹ hồng.","saturation":"Màu dịu hơn.",
                        "contrast":"Tương phản mềm theo mô tả.","density":"Scan sáng hơn chút.",
                        "brightness":"Bản in sáng nhẹ.",
                        "yellow":"Thêm vàng cho ấm.","paperSurface":"Giấy mờ theo yêu cầu."}}
      """;

  /** Profile mặc định của lab A: khác profile AI để phân biệt nguồn. */
  private static final String LAB_DEFAULT_JSON =
      """
      {"scan": {"temperature":-10,"tint":0,"saturation":15,"contrast":10,"density":-0.5},
       "print": {"brightness":0,"cyan":5,"magenta":0,"yellow":0,"paperSurface":"GLOSS"}}
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private LlmClient llmClient;
  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long scanLId;
  private long format135Id;
  private long size4rId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, LAB_NAME);
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.insertScanOption(packageId, "L", 50_000);
    scanLId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            packageId);
    fixture.setAcceptingOrders(labId, true);
    format135Id = fixture.catalogId("film_formats", "135");
    size4rId = fixture.catalogId("print_sizes", "4R");
    jdbcTemplate.update(
        "INSERT INTO print_price_tiers (film_lab_id, print_size_id, min_quantity, unit_price_vnd)"
            + " VALUES (?, ?, 1, 5000)",
        labId,
        size4rId);

    when(llmClient.isAvailable()).thenReturn(true);
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenReturn(new ChatResult(AI_JSON, "gpt-4o-mini", 400, 220));
  }

  @AfterEach
  void cleanUp() {
    String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
    jdbcTemplate.update("DELETE FROM order_print_lines WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    jdbcTemplate.update("DELETE FROM print_price_tiers WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-F26-01 profile AI trong 5 giây, chép vào 2 cuộn và dòng in, lab thấy trên chi tiết đơn")
  void tcF2601_aiProfileCopiedToRollsAndPrintLine() throws Exception {
    putDefaultProfile(LAB_DEFAULT_JSON).andExpect(status().isOk());

    long start = System.nanoTime();
    String profileResponse =
        suggest(DESCRIPTION)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.source").value("AI"))
            .andExpect(jsonPath("$.profile.scan.temperature").value(30))
            .andExpect(jsonPath("$.profile.scan.density").value(0.3))
            .andExpect(jsonPath("$.profile.print.paperSurface").value("MATTE"))
            .andExpect(jsonPath("$.explanations.temperature").value("Tăng nhiệt độ màu cho ảnh ấm."))
            .andExpect(jsonPath("$.explanations.paperSurface").value("Giấy mờ theo yêu cầu."))
            .andExpect(jsonPath("$.explanations.cyan").value("Giữ nguyên"))
            .andExpect(jsonPath("$.explanations.magenta").value("Giữ nguyên"))
            .andExpect(jsonPath("$.fallbackMessage", nullValue()))
            .andExpect(jsonPath("$.clampedFields", hasSize(0)))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000);

    // Chỉ mô tả được gửi cho LLM: không id / email của Photographer.
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.forClass(List.class);
    ArgumentCaptor<ChatOptions> options = ArgumentCaptor.forClass(ChatOptions.class);
    verify(llmClient).chat(messages.capture(), options.capture());
    assertThat(options.getValue().jsonObject()).isTrue();
    assertThat(options.getValue().maxTokens()).isEqualTo(350);
    assertThat(messages.getValue().get(1).content())
        .contains(DESCRIPTION)
        .doesNotContain(photographer.getEmail())
        .doesNotContain(String.valueOf(photographer.getId()));

    String confirmed = confirmedProfile(profileResponse, "AI");
    long orderId = createOrder(confirmed);

    List<Map<String, Object>> rolls =
        jdbcTemplate.queryForList(
            "SELECT scan_profile ->> 'temperature' AS temperature,"
                + " scan_profile ->> 'density' AS density, scan_profile_source"
                + " FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
            orderId);
    assertThat(rolls).hasSize(2);
    assertThat(rolls)
        .allSatisfy(
            roll -> {
              assertThat(roll.get("temperature")).isEqualTo("30");
              assertThat(roll.get("density")).isEqualTo("0.3");
              assertThat(roll.get("scan_profile_source")).isEqualTo("AI");
            });
    Map<String, Object> line =
        jdbcTemplate.queryForMap(
            "SELECT print_profile ->> 'paperSurface' AS paper, print_profile_source"
                + " FROM order_print_lines WHERE service_order_id = ?",
            orderId);
    assertThat(line.get("paper")).isEqualTo("MATTE");
    assertThat(line.get("print_profile_source")).isEqualTo("AI");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT after_data ->> 'profileSource' FROM audit_logs"
                    + " WHERE action = 'ORDER_CREATED' AND target_id = ?",
                String.class,
                orderId))
        .isEqualTo("AI");

    mockMvc
        .perform(get(LAB_ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls", hasSize(2)))
        .andExpect(jsonPath("$.rolls[0].scanProfile.temperature").value(30))
        .andExpect(jsonPath("$.rolls[0].scanProfile.contrast").value(-20))
        .andExpect(jsonPath("$.rolls[0].scanProfileSource").value("AI"))
        .andExpect(jsonPath("$.rolls[1].scanProfile.temperature").value(30))
        .andExpect(jsonPath("$.rolls[1].scanProfileSource").value("AI"))
        .andExpect(jsonPath("$.printLines", hasSize(1)))
        .andExpect(jsonPath("$.printLines[0].printProfile.yellow").value(10))
        .andExpect(jsonPath("$.printLines[0].printProfile.paperSurface").value("MATTE"))
        .andExpect(jsonPath("$.printLines[0].printProfileSource").value("AI"));

    mockMvc
        .perform(
            get(ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].scanProfile.temperature").value(30))
        .andExpect(jsonPath("$.printLines[0].printProfileSource").value("AI"));
  }

  @Test
  @DisplayName("TC-F26-02 LLM trả temperature 180, contrast -300 thì kẹp về 100 và -100, nguồn AI")
  void tcF2602_outOfRangeValuesAreClamped() throws Exception {
    String json =
        AI_JSON
            .replace("\"temperature\":30", "\"temperature\":180")
            .replace("\"contrast\":-20", "\"contrast\":-300");
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenReturn(new ChatResult(json, "gpt-4o-mini", 400, 220));

    suggest(DESCRIPTION)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("AI"))
        .andExpect(jsonPath("$.profile.scan.temperature").value(100))
        .andExpect(jsonPath("$.profile.scan.contrast").value(-100))
        .andExpect(jsonPath("$.clampedFields", containsInAnyOrder("temperature", "contrast")));
  }

  @Test
  @DisplayName(
      "TC-F26-03 LLM quá 5 giây: MSG42, dùng profile mặc định của lab, tạo đơn được, không 5xx")
  void tcF2603_timeoutFallsBackToLabDefault() throws Exception {
    putDefaultProfile(LAB_DEFAULT_JSON).andExpect(status().isOk());
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenAnswer(
            invocation -> {
              Thread.sleep(3_000);
              return new ChatResult(AI_JSON, "gpt-4o-mini", 400, 220);
            });

    long start = System.nanoTime();
    String profileResponse =
        suggest(DESCRIPTION)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.source").value("LAB_DEFAULT"))
            .andExpect(jsonPath("$.profile.scan.temperature").value(-10))
            .andExpect(jsonPath("$.profile.print.paperSurface").value("GLOSS"))
            .andExpect(jsonPath("$.fallbackMessage", containsString(LAB_NAME)))
            .andExpect(
                jsonPath("$.fallbackMessage", containsString("Hồ sơ AI tạm thời không khả dụng")))
            .andExpect(jsonPath("$.explanations").isEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_500);

    long orderId = createOrder(confirmedProfile(profileResponse, "LAB_DEFAULT"));
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT scan_profile_source FROM film_rolls WHERE service_order_id = ?",
                String.class,
                orderId))
        .containsExactly("LAB_DEFAULT", "LAB_DEFAULT");
  }

  @Test
  @DisplayName("B1-09 lab không có profile mặc định, LLM lỗi → NEUTRAL (mọi giá trị 0, giấy LUSTRE)")
  void b109_noLabDefaultFallsBackToNeutral() throws Exception {
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenThrow(new LlmClientException("LLM call /chat/completions returned HTTP 500"));

    suggest(DESCRIPTION)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("NEUTRAL"))
        .andExpect(jsonPath("$.profile.scan.temperature").value(0))
        .andExpect(jsonPath("$.profile.scan.density").value(0.0))
        .andExpect(jsonPath("$.profile.print.cyan").value(0))
        .andExpect(jsonPath("$.profile.print.paperSurface").value("LUSTRE"))
        .andExpect(jsonPath("$.fallbackMessage", containsString(LAB_NAME)));
  }

  @Test
  @DisplayName("B1-09 LLM chưa cấu hình (isAvailable false) → dự phòng, không gọi chat")
  void b109_llmNotConfiguredFallsBack() throws Exception {
    when(llmClient.isAvailable()).thenReturn(false);

    suggest(DESCRIPTION)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("NEUTRAL"))
        .andExpect(jsonPath("$.fallbackMessage", containsString(LAB_NAME)));
    verify(llmClient, never()).chat(anyList(), any(ChatOptions.class));
  }

  @Test
  @DisplayName("B1-09 LLM trả JSON hỏng → dự phòng 200")
  void b109_malformedJsonFallsBack() throws Exception {
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenReturn(new ChatResult("Ảnh ấm thì tăng temperature", "gpt-4o-mini", 1, 1));

    suggest(DESCRIPTION).andExpect(status().isOk()).andExpect(jsonPath("$.source").value("NEUTRAL"));
  }

  @Test
  @DisplayName("B1-09 mô tả không liên quan → 422 AI_PROFILE_NOT_RELEVANT")
  void b109_notRelevant() throws Exception {
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenReturn(new ChatResult("{\"relevant\": false}", "gpt-4o-mini", 300, 5));

    suggest("Lab mở cửa lúc mấy giờ?")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("AI_PROFILE_NOT_RELEVANT"))
        .andExpect(jsonPath("$.detail", containsString("Hãy mô tả lại")));
  }

  @Test
  @DisplayName("B1-09 mô tả > 300 ký tự → 400 (MSG08); mô tả rỗng → 400 (MSG02)")
  void b109_descriptionValidation() throws Exception {
    suggest("a".repeat(301))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("description"))
        .andExpect(jsonPath("$.errors[0].message", containsString("MSG08")));
    suggest("   ")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].message", containsString("MSG02")));
    verify(llmClient, never()).chat(anyList(), any(ChatOptions.class));
  }

  @Test
  @DisplayName("B1-09 lab không tồn tại → 404 LAB_NOT_FOUND")
  void b109_labNotFound() throws Exception {
    mockMvc
        .perform(
            post(PROFILE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"filmLabId\":999999999,\"description\":\"warm\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
  }

  @Test
  @DisplayName("B1-09 khoảng giá trị cho slider: scan ±100, density ±2.0 bước 0.1, CMY ±50")
  void b109_ranges() throws Exception {
    mockMvc
        .perform(get(PROFILE_PATH + "/ranges").header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.scan.temperature.min").value(-100))
        .andExpect(jsonPath("$.scan.temperature.max").value(100))
        .andExpect(jsonPath("$.scan.density.min").value(-2.0))
        .andExpect(jsonPath("$.scan.density.step").value(0.1))
        .andExpect(jsonPath("$.print.cyan.max").value(50))
        .andExpect(jsonPath("$.paperSurfaces", hasSize(3)))
        .andExpect(jsonPath("$.defaultPaperSurface").value("LUSTRE"));
  }

  @Test
  @DisplayName("B1-09 báo giá có profile bằng báo giá không profile (BR-63)")
  void b109_quoteIgnoresProfile() throws Exception {
    String withProfile = quote(orderJson(null, confirmedProfileJson(LAB_DEFAULT_JSON, "MANUAL")));
    String without = quote(orderJson(null, "null"));

    assertThat((Number) JsonPath.read(withProfile, "$.estimatedTotalVnd"))
        .isEqualTo(JsonPath.read(without, "$.estimatedTotalVnd"));
    assertThat(((Number) JsonPath.read(without, "$.estimatedTotalVnd")).longValue())
        .isEqualTo(270_000L);
  }

  @Test
  @DisplayName("B1-09 đổi profile mặc định của lab sau khi tạo đơn không đổi profile của đơn")
  void b109_changingLabDefaultDoesNotChangeOrder() throws Exception {
    putDefaultProfile(LAB_DEFAULT_JSON).andExpect(status().isOk());
    long orderId = createOrder(confirmedProfileJson(LAB_DEFAULT_JSON, "LAB_DEFAULT"));

    putDefaultProfile(LAB_DEFAULT_JSON.replace("\"temperature\":-10", "\"temperature\":50"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.profile.scan.temperature").value(50));

    mockMvc
        .perform(get(LAB_ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].scanProfile.temperature").value(-10))
        .andExpect(jsonPath("$.rolls[0].scanProfileSource").value("LAB_DEFAULT"))
        .andExpect(jsonPath("$.printLines[0].printProfile.paperSurface").value("GLOSS"));
  }

  @Test
  @DisplayName("B1-09 tạo đơn: server kẹp lại profile client gửi, nguồn MANUAL giữ nguyên")
  void b109_createClampsClientProfile() throws Exception {
    String outOfRange =
        LAB_DEFAULT_JSON
            .replace("\"temperature\":-10", "\"temperature\":250")
            .replace("\"cyan\":5", "\"cyan\":-90");
    long orderId = createOrder(confirmedProfileJson(outOfRange, "MANUAL"));

    Map<String, Object> roll =
        jdbcTemplate.queryForMap(
            "SELECT scan_profile ->> 'temperature' AS temperature, scan_profile_source"
                + " FROM film_rolls WHERE service_order_id = ? AND roll_sequence = 1",
            orderId);
    assertThat(roll.get("temperature")).isEqualTo("100");
    assertThat(roll.get("scan_profile_source")).isEqualTo("MANUAL");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT print_profile ->> 'cyan' FROM order_print_lines WHERE service_order_id = ?",
                String.class,
                orderId))
        .isEqualTo("-50");
  }

  @Test
  @DisplayName("B1-09 tạo đơn không có profile: cột profile để trống")
  void b109_createWithoutProfile() throws Exception {
    long orderId = createOrder("null");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM film_rolls WHERE service_order_id = ?"
                    + " AND scan_profile IS NULL AND scan_profile_source IS NULL",
                Integer.class,
                orderId))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("B1-09 lab đặt profile mặc định ngoài khoảng → 400 (không kẹp); hợp lệ thì lưu và ghi audit")
  void b109_labDefaultProfileValidationAndAudit() throws Exception {
    mockMvc
        .perform(get(DEFAULT_PROFILE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.profile", nullValue()));

    putDefaultProfile(LAB_DEFAULT_JSON.replace("\"temperature\":-10", "\"temperature\":120"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("scan.temperature"));
    putDefaultProfile(LAB_DEFAULT_JSON.replace("-0.5", "-0.55"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("scan.density"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT default_scan_print_profile IS NULL FROM film_labs WHERE id = ?",
                Boolean.class,
                labId))
        .isTrue();

    putDefaultProfile(LAB_DEFAULT_JSON)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.profile.scan.temperature").value(-10));
    mockMvc
        .perform(get(DEFAULT_PROFILE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.profile.scan.density").value(-0.5))
        .andExpect(jsonPath("$.profile.print.paperSurface").value("GLOSS"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT after_data ->> 'temperature' FROM audit_logs"
                    + " WHERE action = 'LAB_DEFAULT_PROFILE_UPDATED' AND target_id = ?",
                String.class,
                labId))
        .isEqualTo("-10");
  }

  @Test
  @DisplayName("B1-09 Film Lab Owner không gọi được API đề xuất profile (403)")
  void b109_ownerCannotSuggest() throws Exception {
    mockMvc
        .perform(
            post(PROFILE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content(suggestJson(DESCRIPTION)))
        .andExpect(status().isForbidden());
  }

  // --- helpers ---

  private ResultActions suggest(String description) throws Exception {
    return mockMvc.perform(
        post(PROFILE_PATH)
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(suggestJson(description)));
  }

  private String suggestJson(String description) {
    return "{\"filmLabId\":%d,\"description\":\"%s\"}".formatted(labId, description);
  }

  private ResultActions putDefaultProfile(String profileJson) throws Exception {
    return mockMvc.perform(
        put(DEFAULT_PROFILE_PATH)
            .header(HttpHeaders.AUTHORIZATION, bearer(owner))
            .contentType(MediaType.APPLICATION_JSON)
            .content(profileJson));
  }

  /** Lấy {@code profile} từ response đề xuất làm profile Photographer xác nhận. */
  private static String confirmedProfile(String suggestResponse, String source) {
    Map<String, Object> profile = JsonPath.read(suggestResponse, "$.profile");
    return confirmedProfileJson(JsonPath.parse(profile).jsonString(), source);
  }

  private static String confirmedProfileJson(String profileJson, String source) {
    return "{\"profile\":%s,\"source\":\"%s\"}".formatted(profileJson, source);
  }

  /** Đơn PAY_AT_LAB, tự mang phim, 2 cuộn 35 mm + scan L, 1 dòng in 4R × 10 cho cả đơn. */
  private String orderJson(UUID idempotencyKey, String profileJson) {
    String key = idempotencyKey == null ? "null" : "\"" + idempotencyKey + "\"";
    List<String> rolls = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      rolls.add(
          """
          {"filmStockNameText":"Kodak Gold 200","filmFormatId":%d,"exposureCount":36,
           "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}
          """
              .formatted(format135Id, packageId, scanLId));
    }
    return """
        {"idempotencyKey":%s,"filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB",
         "rolls":[%s],
         "printLines":[{"printSizeId":%d,"quantity":10,"rollSequence":null}],
         "profile":%s}
        """
        .formatted(key, labId, String.join(",", rolls), size4rId, profileJson);
  }

  private long createOrder(String profileJson) throws Exception {
    String response =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(orderJson(UUID.randomUUID(), profileJson)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private String quote(String body) throws Exception {
    return mockMvc
        .perform(
            post(ORDERS_PATH + "/quote")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
