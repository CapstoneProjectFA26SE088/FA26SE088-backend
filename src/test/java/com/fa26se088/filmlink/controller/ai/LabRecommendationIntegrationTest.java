package com.fa26se088.filmlink.controller.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-01 (UC18, F-07, BR-11, BR-28, BR-34, BR-43, NFR-REL-04): {@code GET
 * /api/v1/ai/lab-recommendations} trên DB thật (schema test), timeout LLM mặc định 1500 ms.
 *
 * <p>{@link LlmClient} là mock (không gọi Internet). Lab đặt quanh điểm gốc riêng của lớp này
 * (12.2388, 109.1967), lệch vĩ độ 0.008993° ≈ 1 km, để lab của lớp test khác không lọt vào bán
 * kính. Mỗi test tạo Photographer mới nên không trúng cache của test khác.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabRecommendationIntegrationTest {

  private static final String PATH = "/api/v1/ai/lab-recommendations";
  private static final String ORIGIN_LAT = "12.238800";
  private static final String ORIGIN_LNG = "109.196700";

  private static final List<String> CRITERION_CODES =
      List.of("PROFILE_MATCH", "DISTANCE", "RATING", "ON_TIME", "ORDER_HISTORY");

  /** NFR-REL-04: mọi response gợi ý ≤ 2 giây. */
  private static final long MAX_RESPONSE_MS = 2_000;

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private LlmClient llmClient;

  private FilmLabFixture fixture;
  private UserAccount photographer;
  private final List<Long> labIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    when(llmClient.isAvailable()).thenReturn(true);
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM ai_interactions WHERE user_account_id = ?", photographer.getId());
    for (Long labId : labIds) {
      String orders = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
      jdbcTemplate.update("DELETE FROM lab_reviews WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orders + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM lab_sanctions WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM commission_debts WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM commission_rate_rules WHERE film_lab_id = ?", labId);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-F07-03 LLM time out → rule-based ≤ 2 s, fallback = true, ai_interactions FALLBACK")
  void tcF0703_llmTimeout_ruleBasedFallbackWithin2s() throws Exception {
    long near = labAt("Gợi Ý Gần", 1, "E6", "120", 150_000);
    long far = labAt("Gợi Ý Xa", 6, "E6", "120", 120_000);
    llmSleeps(10_000);

    long start = System.nanoTime();
    String body =
        recommend("filmFormatId", id("film_formats", "120"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fallback").value(true))
            .andExpect(jsonPath("$.messageCode").value("MSG29"))
            .andExpect(jsonPath("$.cached").value(false))
            .andExpect(jsonPath("$.radiusKm").value(10.0))
            .andExpect(jsonPath("$.radiusExpandedTo", nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(elapsedMs).isLessThanOrEqualTo(MAX_RESPONSE_MS);
    assertThat(labIdsOf(body)).containsExactly(near, far);
    List<String> reasons = JsonPath.read(body, "$.items[*].reason");
    assertThat(reasons.getFirst()).contains("120").contains("km");
    List<Boolean> sponsored = JsonPath.read(body, "$.items[*].sponsored");
    assertThat(sponsored).containsOnly(false);

    Map<String, Object> interaction = onlyInteraction();
    assertThat(interaction.get("feature")).isEqualTo("LAB_RECOMMENDATION");
    assertThat(interaction.get("status")).isEqualTo("FALLBACK");
    assertThat(interaction.get("is_fallback")).isEqualTo(true);
    assertThat(((Number) interaction.get("latency_ms")).longValue())
        .isLessThanOrEqualTo(MAX_RESPONSE_MS);
    assertThat((String) interaction.get("error_message")).contains("timed out");
  }

  @Test
  @DisplayName("TC-NFR-04 gợi ý 20 lần với LLM treo 10 s: mọi response ≤ 2 s, không 5xx")
  void tcNfr04_twentyCallsWithHangingLlm() throws Exception {
    labAt("Gợi Ý NFR", 2, "C41", "135", 60_000);
    llmSleeps(10_000);

    List<Long> durations = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      long start = System.nanoTime();
      int status =
          mockMvc
              .perform(
                  get(PATH)
                      .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                      .param("lat", ORIGIN_LAT)
                      .param("lng", ORIGIN_LNG))
              .andReturn()
              .getResponse()
              .getStatus();
      durations.add((System.nanoTime() - start) / 1_000_000);
      assertThat(status).isEqualTo(200);
    }

    assertThat(durations).allSatisfy(ms -> assertThat(ms).isLessThanOrEqualTo(MAX_RESPONSE_MS));
    // Lần 2..20 trúng cache: chỉ một lần gọi LLM, một dòng ai_interactions.
    verify(llmClient, times(1)).chat(anyList(), any(ChatOptions.class));
    assertThat(interactionCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("B1-01 LLM trả lý do hợp lệ → fallback = false, thứ tự giữ nguyên theo score, câu lý do của AI")
  void validLlmReasons_keepServerOrder() throws Exception {
    long near = labAt("Gợi Ý Gần", 1, "E6", "120", 150_000);
    long mid = labAt("Gợi Ý Vừa", 4, "E6", "120", 120_000);
    long far = labAt("Gợi Ý Xa", 8, "E6", "120", 90_000);
    // LLM liệt kê lab theo thứ tự ngược: server vẫn giữ thứ tự theo điểm.
    llmReturns(
        "{\"reasons\":[{\"labId\":%d,\"reason\":\"AI: xa nhất nhưng rẻ.\"},"
                .formatted(far)
            + "{\"labId\":%d,\"reason\":\"AI: khoảng cách vừa.\"},".formatted(mid)
            + "{\"labId\":%d,\"reason\":\"AI: gần nhà bạn nhất.\"}]}".formatted(near));

    String body =
        recommend("filmProcessId", id("film_processes", "E6"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fallback").value(false))
            .andExpect(jsonPath("$.messageCode", nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(labIdsOf(body)).containsExactly(near, mid, far);
    List<Number> scores = JsonPath.read(body, "$.items[*].score");
    assertThat(scores.get(0).doubleValue()).isGreaterThan(scores.get(1).doubleValue());
    assertThat(scores.get(1).doubleValue()).isGreaterThan(scores.get(2).doubleValue());
    assertThat(JsonPath.<List<String>>read(body, "$.items[*].reason"))
        .containsExactly("AI: gần nhà bạn nhất.", "AI: khoảng cách vừa.", "AI: xa nhất nhưng rẻ.");
    assertThat(onlyInteraction().get("status")).isEqualTo("SUCCEEDED");

    // Chỉ dữ liệu lab và sở thích được gửi: không id / email user, không toạ độ.
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.forClass(List.class);
    verify(llmClient).chat(messages.capture(), any(ChatOptions.class));
    String userContent = messages.getValue().get(1).content();
    assertThat(userContent)
        .contains("Gợi Ý Gần")
        .contains("E-6")
        .doesNotContain(photographer.getEmail())
        .doesNotContain("\"accountId\"")
        .doesNotContain(ORIGIN_LAT.substring(0, 6))
        .doesNotContain(ORIGIN_LNG.substring(0, 6));
  }

  @Test
  @DisplayName("B1-01 LLM trả muộn (sau 1,5 s, trước 10 s) → lần này dự phòng, lần sau trong cache có câu của AI, criteria[] giữ nguyên (UC18 N-04)")
  void lateLlmReasons_upgradeCache() throws Exception {
    long lab = labAt("Gợi Ý Muộn", 1, "C41", "135", 60_000);
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenAnswer(
            invocation -> {
              Thread.sleep(2_000);
              return new ChatResult(
                  "{\"reasons\":[{\"labId\":%d,\"reason\":\"AI: câu viết muộn.\"}]}"
                      .formatted(lab),
                  "gpt-4o-mini",
                  300,
                  40);
            });

    String first =
        bodyOf(
            recommend()
                .andExpect(jsonPath("$.fallback").value(true))
                .andExpect(jsonPath("$.cached").value(false)));
    Thread.sleep(1_500);

    String second =
        bodyOf(
            recommend()
                .andExpect(jsonPath("$.cached").value(true))
                .andExpect(jsonPath("$.fallback").value(false))
                .andExpect(jsonPath("$.messageCode", nullValue()))
                .andExpect(jsonPath("$.items[0].reason").value("AI: câu viết muộn.")));
    // UC18 N-04: câu lý do được thay trong cache, criteria[] giữ nguyên.
    assertCompleteCriteria(second);
    assertThat(JsonPath.<Object>read(second, "$.items[*].criteria"))
        .isEqualTo(JsonPath.<Object>read(first, "$.items[*].criteria"));
    verify(llmClient, times(1)).chat(anyList(), any(ChatOptions.class));
  }

  @Test
  @DisplayName("B1-01 lab nợ hoa hồng quá hạn bị loại khỏi gợi ý nhưng vẫn có trong tìm kiếm (BR-11)")
  void overdueDebtLab_excludedFromRecommendationOnly() throws Exception {
    long clean = labAt("Gợi Ý Sạch Nợ", 1, "C41", "135", 60_000);
    long inDebt = labAt("Gợi Ý Nợ Quá Hạn", 2, "C41", "135", 50_000);
    long sanctioned = labAt("Gợi Ý Bị Chế Tài", 3, "C41", "135", 55_000);
    long debt = overdueDebt(inDebt);
    jdbcTemplate.update(
        "INSERT INTO lab_sanctions (film_lab_id, commission_debt_id, sanction_level)"
            + " VALUES (?, ?, 1)",
        sanctioned,
        paidDebt(sanctioned));
    llmUnavailable();

    String body = recommend().andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
    assertThat(labIdsOf(body)).containsExactly(clean);

    String search =
        mockMvc
            .perform(
                get("/api/v1/public/film-labs")
                    .param("lat", ORIGIN_LAT)
                    .param("lng", ORIGIN_LNG)
                    .param("radiusKm", "10")
                    .param("size", "100"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    List<Number> found = JsonPath.read(search, "$.content[*].id");
    assertThat(found.stream().map(Number::longValue).toList()).contains(clean, inDebt, sanctioned);
    assertThat(debt).isPositive();
  }

  @Test
  @DisplayName("B1-01 lab không khớp quy trình / khổ bị loại; lab không có gói giá không xuất hiện (BR-34)")
  void hardFilters_andLabsWithoutPrices() throws Exception {
    long match = labAt("Gợi Ý Khớp", 1, "E6", "120", 150_000);
    labAt("Gợi Ý Sai Quy Trình", 1, "C41", "120", 70_000);
    labAt("Gợi Ý Sai Khổ", 1, "E6", "135", 80_000);
    long withdrawn = labAt("Gợi Ý Hết Gói", 1, "E6", "120", 90_000);
    jdbcTemplate.update(
        "UPDATE service_packages SET status = 'WITHDRAWN' WHERE film_lab_id = ?", withdrawn);
    llmUnavailable();

    String body =
        recommend(
                "filmFormatId", id("film_formats", "120"),
                "filmProcessId", id("film_processes", "E6"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fallback").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(labIdsOf(body)).containsExactly(match);
  }

  @Test
  @DisplayName("B1-01 cold start: user chưa có đơn → coldStart = true, vẫn có kết quả")
  void coldStart_stillHasResults() throws Exception {
    long lab = labAt("Gợi Ý Người Mới", 2, "BW", "135", 40_000);
    llmUnavailable();

    String body =
        recommend()
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.coldStart").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(labIdsOf(body)).containsExactly(lab);
  }

  @Test
  @DisplayName("B1-01 lịch sử đơn: user có đơn CLOSED → coldStart = false, lab từng đặt được cộng điểm")
  void orderHistory_boostsLabOrderedBefore() throws Exception {
    long usual = labAt("Gợi Ý Quen", 3, "C41", "135", 60_000);
    long other = labAt("Gợi Ý Lạ", 3, "C41", "135", 60_000);
    closedOrderWithRoll(photographer, usual);
    llmUnavailable();

    String body =
        recommend()
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.coldStart").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(labIdsOf(body)).containsExactly(usual, other);
    assertThat(JsonPath.<String>read(body, "$.items[0].reason")).contains("từng đặt");
  }

  @Test
  @DisplayName("B1-01 bán kính 10 km rỗng → nới 20 km, radiusExpandedTo = 20")
  void emptyRadius_expandsOneStep() throws Exception {
    long lab = labAt("Gợi Ý 15 km", 15, "C41", "135", 60_000);
    llmUnavailable();

    String body =
        recommend("radiusKm", "10")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.radiusKm").value(10.0))
            .andExpect(jsonPath("$.radiusExpandedTo").value(20.0))
            .andExpect(jsonPath("$.notice").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(labIdsOf(body)).containsExactly(lab);
  }

  @Test
  @DisplayName("B1-01 cache 15 phút: gọi lần hai không gọi LLM, cached = true, không thêm ai_interactions")
  void cache_secondCallSkipsLlm() throws Exception {
    long lab = labAt("Gợi Ý Cache", 1, "C41", "135", 60_000);
    llmReturns("{\"reasons\":[{\"labId\":%d,\"reason\":\"AI: gần nhà.\"}]}".formatted(lab));

    recommend()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cached").value(false))
        .andExpect(jsonPath("$.fallback").value(false));
    recommend()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cached").value(true))
        .andExpect(jsonPath("$.items[0].reason").value("AI: gần nhà."));

    verify(llmClient, times(1)).chat(anyList(), any(ChatOptions.class));
    assertThat(interactionCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("B1-01 BR-28 điểm không dùng hoa hồng: hai lab chỉ khác tỉ lệ hoa hồng có điểm bằng nhau")
  void commissionRate_doesNotChangeScore() throws Exception {
    long highCommission = labAt("Gợi Ý Hoa Hồng 30%", 2, "C41", "135", 60_000);
    long zeroCommission = labAt("Gợi Ý Hoa Hồng 0%", 2, "C41", "135", 60_000);
    insertCommissionRule(highCommission, "30.00");
    insertCommissionRule(zeroCommission, "0.00");
    llmUnavailable();

    String body = recommend().andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString(StandardCharsets.UTF_8);

    List<Number> scores = JsonPath.read(body, "$.items[*].score");
    assertThat(scores).hasSize(2);
    assertThat(scores.get(0).doubleValue()).isEqualTo(scores.get(1).doubleValue());
    // Hoà điểm và khoảng cách → id nhỏ trước, không theo hoa hồng.
    assertThat(labIdsOf(body)).containsExactly(highCommission, zeroCommission);
  }

  @Test
  @DisplayName("B1-01 LLM chưa cấu hình → không gọi LLM, fallback = true; chỉ gửi lat → 400")
  void llmNotConfigured_andInvalidCoordinates() throws Exception {
    labAt("Gợi Ý Không AI", 1, "C41", "135", 60_000);
    llmUnavailable();

    recommend()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fallback").value(true))
        .andExpect(jsonPath("$.messageCode").value("MSG29"));
    verify(llmClient, never()).chat(anyList(), any(ChatOptions.class));

    mockMvc
        .perform(
            get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(photographer)).param("lat", "12.2"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  @Test
  @DisplayName("B1-01 chỉ Photographer: Film Lab Owner → 403, không token → 401")
  void onlyPhotographer() throws Exception {
    UserAccount owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden());
    mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC18 N-04 criteria[]: đủ 5 tiêu chí cho mọi lab, review HIDDEN không tính, cache giữ nguyên")
  void criteria_realReviews_andCache() throws Exception {
    long rated = labAt("Tiêu Chí Có Review", 2, "E6", "120", 150_000);
    long unrated = labAt("Tiêu Chí Chưa Review", 4, "E6", "120", 120_000);
    UserAccount reviewer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    review(reviewer, rated, 5, "VISIBLE");
    review(reviewer, rated, 4, "VISIBLE");
    review(reviewer, rated, 1, "HIDDEN");
    llmReturns(
        "{\"reasons\":[{\"labId\":%d,\"reason\":\"AI: gần nhà.\"},{\"labId\":%d,\"reason\":\"AI: rẻ.\"}]}"
            .formatted(rated, unrated));
    String[] filter = {
      "filmFormatId", id("film_formats", "120"), "filmProcessId", id("film_processes", "E6")
    };

    String first =
        bodyOf(
            recommend(filter)
                .andExpect(jsonPath("$.cached").value(false))
                .andExpect(jsonPath("$.fallback").value(false)));

    assertThat(labIdsOf(first)).containsExactly(rated, unrated);
    assertCompleteCriteria(first);
    assertThat(JsonPath.<List<String>>read(first, "$.items[0].criteria[*].evidence"))
        .containsExactly(
            "Bán khổ 120 và quy trình E-6 bạn đang tìm",
            "Cách bạn 2,0 km trong bán kính 10 km",
            "4,5/5 từ 2 đánh giá",
            "Chưa đủ đơn để tính: dùng mức trung tính",
            "Bạn chưa có đơn hoàn tất ở lab này");
    assertThat(JsonPath.<List<Boolean>>read(first, "$.items[*].criteria[2].neutral"))
        .containsExactly(false, true);

    String second = bodyOf(recommend(filter).andExpect(jsonPath("$.cached").value(true)));
    assertThat(JsonPath.<Object>read(second, "$.items[*].criteria"))
        .isEqualTo(JsonPath.<Object>read(first, "$.items[*].criteria"));
  }

  @Test
  @DisplayName("UC18 N-04 LLM lỗi: fallback = true, criteria[] vẫn đủ; sở thích lấy từ lịch sử đơn")
  void criteria_whenLlmFails() throws Exception {
    long usual = labAt("Tiêu Chí Quen", 1, "C41", "135", 60_000);
    closedOrderWithRoll(photographer, usual);
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenThrow(new IllegalStateException("LLM down"));

    String body = bodyOf(recommend().andExpect(jsonPath("$.fallback").value(true)));

    assertCompleteCriteria(body);
    assertThat(JsonPath.<String>read(body, "$.items[0].criteria[0].evidence"))
        .endsWith("bạn hay đặt");
    assertThat(JsonPath.<String>read(body, "$.items[0].criteria[4].evidence"))
        .isEqualTo("Bạn từng hoàn tất đơn ở lab này");
  }

  @Test
  @DisplayName("UC18 N-04 không gửi toạ độ: DISTANCE included = false, các số là null")
  void criteria_withoutCoordinates() throws Exception {
    labAt("Tiêu Chí Không Vị Trí", 1, "E6", "120", 60_000);
    llmUnavailable();

    String body =
        bodyOf(
            mockMvc.perform(
                get(PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .param("filmFormatId", id("film_formats", "120"))
                    .param("filmProcessId", id("film_processes", "E6"))));

    assertCompleteCriteria(body);
    Map<String, Object> distance = JsonPath.read(body, "$.items[0].criteria[1]");
    assertThat(distance)
        .containsEntry("included", false)
        .containsEntry("effectiveWeight", null)
        .containsEntry("value", null)
        .containsEntry("points", null);
    assertThat(JsonPath.<Double>read(body, "$.items[0].criteria[0].effectiveWeight"))
        .isEqualTo(46.7);
  }

  @Test
  @DisplayName("UC18 N-04 GET /criteria: 200, weight khớp scorer, không gọi LLM, không ghi ai_interactions")
  void criteriaDescription() throws Exception {
    String body =
        bodyOf(
            mockMvc.perform(
                get(PATH + "/criteria").header(HttpHeaders.AUTHORIZATION, bearer(photographer))));

    assertThat(JsonPath.<List<String>>read(body, "$.criteria[*].code"))
        .containsExactlyElementsOf(CRITERION_CODES);
    assertThat(JsonPath.<List<Double>>read(body, "$.criteria[*].weight"))
        .containsExactly(
            LabRecommendationScorer.WEIGHT_PROFILE,
            LabRecommendationScorer.WEIGHT_DISTANCE,
            LabRecommendationScorer.WEIGHT_RATING,
            LabRecommendationScorer.WEIGHT_ON_TIME,
            LabRecommendationScorer.WEIGHT_HISTORY);
    assertThat(JsonPath.<Double>read(body, "$.neutralValue"))
        .isEqualTo(LabRecommendationScorer.NEUTRAL);
    verify(llmClient, never()).chat(anyList(), any(ChatOptions.class));
    assertThat(interactionCount()).isZero();
  }

  @Test
  @DisplayName("UC18 N-04 GET /criteria: không token → 401, Film Lab Owner → 403")
  void criteriaDescription_onlyPhotographer() throws Exception {
    UserAccount owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    mockMvc.perform(get(PATH + "/criteria")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get(PATH + "/criteria").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden());
  }

  // --- helpers ---

  private static String bodyOf(ResultActions actions) throws Exception {
    return actions
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /** Mọi lab có đủ năm tiêu chí đúng thứ tự, có evidence, tổng points lệch score tối đa 0,2. */
  private static void assertCompleteCriteria(String body) {
    List<Map<String, Object>> items = JsonPath.read(body, "$.items[*]");
    assertThat(items).isNotEmpty();
    for (int i = 0; i < items.size(); i++) {
      String criteria = "$.items[" + i + "].criteria[*]";
      assertThat(JsonPath.<List<String>>read(body, criteria + ".code"))
          .containsExactlyElementsOf(CRITERION_CODES);
      assertThat(JsonPath.<List<String>>read(body, criteria + ".evidence"))
          .hasSize(CRITERION_CODES.size())
          .noneMatch(String::isBlank);
      double points =
          JsonPath.<List<Number>>read(body, criteria + ".points").stream()
              .filter(Objects::nonNull)
              .mapToDouble(Number::doubleValue)
              .sum();
      assertThat(points)
          .isCloseTo(((Number) items.get(i).get("score")).doubleValue(), within(0.2 + 1e-6));
    }
  }

  /** Review của {@code author} cho một đơn CLOSED mới ở lab, đặt thẳng trạng thái trong DB. */
  private void review(UserAccount author, long labId, int rating, String status) {
    jdbcTemplate.update(
        "INSERT INTO lab_reviews (service_order_id, film_lab_id, author_account_id, rating,"
            + " content, status) VALUES (?, ?, ?, ?, 'Lab tráng phim đẹp, sẽ quay lại.', ?)",
        closedOrderWithRoll(author, labId),
        labId,
        author.getId(),
        rating,
        status);
  }

  /** Lab hiển thị công khai cách điểm gốc {@code km} về phía bắc, có một gói đang bán. */
  private long labAt(String name, int km, String processCode, String formatCode, long priceVnd) {
    long labId = fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), name);
    labIds.add(labId);
    String latitude =
        new BigDecimal(ORIGIN_LAT)
            .add(BigDecimal.valueOf(km * 0.008993))
            .setScale(6, RoundingMode.HALF_UP)
            .toPlainString();
    fixture.setCoordinates(labId, latitude, ORIGIN_LNG);
    fixture.insertReadyMachines(labId);
    fixture.insertPackage(
        labId, processCode + " " + formatCode, "DEVELOPING", processCode, formatCode, priceVnd,
        "ON_SALE");
    fixture.setAcceptingOrders(labId, true);
    return labId;
  }

  /** Kỳ nợ UNPAID đã quá hạn từ 3 tháng trước; trả id. */
  private long overdueDebt(long labId) {
    LocalDate period = LocalDate.now().minusMonths(3).withDayOfMonth(1);
    return jdbcTemplate.queryForObject(
        "INSERT INTO commission_debts (film_lab_id, billing_period, due_date, total_amount_vnd)"
            + " VALUES (?, ?, ?, 100000) RETURNING id",
        Long.class,
        labId,
        period,
        period.plusMonths(1).plusDays(9));
  }

  /**
   * Kỳ nợ đã PAID (không còn quá hạn) để gắn chế tài chưa gỡ: chứng minh chế tài tự nó cũng loại
   * lab.
   */
  private long paidDebt(long labId) {
    LocalDate period = LocalDate.now().minusMonths(3).withDayOfMonth(1);
    return jdbcTemplate.queryForObject(
        "INSERT INTO commission_debts (film_lab_id, billing_period, due_date, total_amount_vnd,"
            + " paid_amount_vnd, status, settled_at) VALUES (?, ?, ?, 100000, 100000, 'PAID', now())"
            + " RETURNING id",
        Long.class,
        labId,
        period,
        period.plusMonths(1).plusDays(9));
  }

  private void insertCommissionRule(long labId, String ratePercent) {
    jdbcTemplate.update(
        "INSERT INTO commission_rate_rules (film_lab_id, rate_percent, created_by_account_id)"
            + " VALUES (?, CAST(? AS numeric), ?)",
        labId,
        ratePercent,
        photographer.getId());
  }

  /** Đơn CLOSED của {@code account} ở lab, kèm một cuộn C-41 135; trả id đơn. */
  private long closedOrderWithRoll(UserAccount account, long labId) {
    Long orderId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders
                (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
                 service_tier, film_handover_method, payment_method, estimated_total_vnd,
                 expected_return_at, delivered_at, closed_at)
            VALUES (?, ?, ?, ?, 'CLOSED', 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 60000,
                    now() - interval '20 days', now() - interval '18 days',
                    now() - interval '10 days')
            RETURNING id
            """,
            Long.class,
            "IT" + UUID.randomUUID().toString().substring(0, 12),
            UUID.randomUUID(),
            account.getId(),
            labId);
    Long packageId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_packages WHERE film_lab_id = ? LIMIT 1", Long.class, labId);
    jdbcTemplate.update(
        """
        INSERT INTO film_rolls
            (service_order_id, roll_sequence, film_stock_name_text, film_format_id,
             film_process_id, service_package_id, exposure_count, unit_price_vnd, status)
        VALUES (?, 1, 'Kodak Portra 400', ?, ?, ?, 36, 60000, 'RECEIVED')
        """,
        orderId,
        fixture.catalogId("film_formats", "135"),
        fixture.catalogId("film_processes", "C41"),
        packageId);
    return orderId;
  }

  private void llmSleeps(long millis) {
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenAnswer(
            invocation -> {
              Thread.sleep(millis);
              return new ChatResult("{\"reasons\":[]}", "gpt-4o-mini", 300, 10);
            });
  }

  private void llmReturns(String json) {
    when(llmClient.chat(anyList(), any(ChatOptions.class)))
        .thenReturn(new ChatResult(json, "gpt-4o-mini", 320, 60));
  }

  private void llmUnavailable() {
    when(llmClient.isAvailable()).thenReturn(false);
  }

  /** GET gợi ý quanh điểm gốc với các cặp tham số {@code name, value}. */
  private ResultActions recommend(String... params)
      throws Exception {
    var request =
        get(PATH)
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .param("lat", ORIGIN_LAT)
            .param("lng", ORIGIN_LNG);
    for (int i = 0; i < params.length; i += 2) {
      request.param(params[i], params[i + 1]);
    }
    return mockMvc.perform(request);
  }

  private List<Long> labIdsOf(String body) {
    List<Number> ids = JsonPath.read(body, "$.items[*].labId");
    return ids.stream().map(Number::longValue).collect(Collectors.toList());
  }

  private Map<String, Object> onlyInteraction() {
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT * FROM ai_interactions WHERE user_account_id = ?", photographer.getId());
    assertThat(rows).hasSize(1);
    return rows.getFirst();
  }

  private long interactionCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM ai_interactions WHERE user_account_id = ?",
        Long.class,
        photographer.getId());
  }

  private String id(String table, String code) {
    return String.valueOf(fixture.catalogId(table, code));
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
