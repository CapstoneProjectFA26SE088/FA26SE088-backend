package com.fa26se088.filmlink.controller.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.controller.order.SqlStatementCounter;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A5: {@code GET /api/v1/admin/dashboard/overview}. KPI tính trên toàn bộ bảng đơn mà schema test
 * dùng chung, nên số theo kỳ đo ở tháng 1–2/2021 (không test nào khác dùng), còn số hiện tại đo bằng
 * chênh lệch trước và sau khi chèn.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminDashboardIntegrationTest {

  private static final String PATH = "/api/v1/admin/dashboard/overview";
  private static final String JANUARY = "?from=2021-01-01T00:00:00Z&to=2021-02-01T00:00:00Z";
  private static final String FEBRUARY = "?from=2021-02-01T00:00:00Z&to=2021-03-01T00:00:00Z";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount admin;
  private UserAccount owner;
  private UserAccount photographer;
  private long labA;
  private long labB;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labA = fixture.createLab(owner, "Lab A");
    labB = fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), "Lab B");
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM service_orders WHERE photographer_account_id = ?", photographer.getId());
    fixture.cleanUp();
  }

  @Test
  @DisplayName("A5 UC56 KPI đúng từng con số: trạng thái, tạo, đóng, huỷ theo nguồn, quá hạn, BR-43, top lab")
  void kpis() throws Exception {
    String before = overview(JANUARY);

    // Đóng trong kỳ: 48 giờ đúng hạn, 120 giờ trễ, 30 giờ đúng hạn.
    closed(labA, "2021-01-05T00:00:00Z", "2021-01-06T00:00:00Z", "2021-01-06T00:00:00Z");
    closed(labA, "2021-01-08T00:00:00Z", "2021-01-07T00:00:00Z", "2021-01-09T00:00:00Z");
    closed(labB, "2021-01-04T06:00:00Z", "2021-01-05T00:00:00Z", "2021-01-10T00:00:00Z");
    // Huỷ trong kỳ; đơn đầu có ngày hẹn trong kỳ nhưng không tính vào BR-43.
    Map<String, Object> rejected = cancelled(owner.getId());
    rejected.put("rejection_reason", "Lab hỏng máy tráng.");
    insert(labA, "CANCELLED", rejected);
    Map<String, Object> byCustomer = cancelled(photographer.getId());
    byCustomer.put("promised_return_at", at("2021-01-06T00:00:00Z"));
    byCustomer.put("machine_assignment_confirmed_at", at("2021-01-03T00:00:00Z"));
    insert(labA, "CANCELLED", byCustomer);
    insert(labA, "CANCELLED", cancelled(null));
    insert(labB, "CANCELLED", cancelled(null));
    // Chưa trả, đã quá hẹn: tới hạn nhưng không đúng hạn.
    insert(
        labA,
        "IN_PROCESSING",
        dates("2021-01-03T00:00:00Z", "2021-01-07T00:00:00Z", null));
    // Ngoài kỳ: mốc kết thúc của kỳ không được tính.
    Map<String, Object> february = dates("2021-01-31T00:00:00Z", "2021-02-01T00:00:00Z", null);
    february.put("created_at", at("2021-02-01T00:00:00Z"));
    february.put("delivered_at", at("2021-02-01T00:00:00Z"));
    february.put("closed_at", at("2021-02-01T00:00:00Z"));
    insert(labB, "CLOSED", february);

    String after = overview(JANUARY);

    assertThat(JsonPath.<String>read(after, "$.from")).isEqualTo("2021-01-01T00:00:00Z");
    assertThat(JsonPath.<String>read(after, "$.to")).isEqualTo("2021-02-01T00:00:00Z");
    Map<String, Integer> statusBefore = JsonPath.read(before, "$.orders.byStatus");
    Map<String, Integer> statusAfter = JsonPath.read(after, "$.orders.byStatus");
    assertThat(statusAfter.keySet())
        .containsExactlyElementsOf(
            Arrays.stream(ServiceOrderStatus.values()).map(Enum::name).toList());
    assertThat(statusAfter.get("CLOSED") - statusBefore.get("CLOSED")).isEqualTo(4);
    assertThat(statusAfter.get("CANCELLED") - statusBefore.get("CANCELLED")).isEqualTo(4);
    assertThat(statusAfter.get("IN_PROCESSING") - statusBefore.get("IN_PROCESSING")).isEqualTo(1);
    assertThat(number(after, "overdueNow") - number(before, "overdueNow")).isEqualTo(1);

    assertThat(number(after, "createdInPeriod")).isEqualTo(8);
    assertThat(number(after, "closedInPeriod")).isEqualTo(3);
    assertThat(number(after, "cancelledInPeriod.total")).isEqualTo(4);
    assertThat(number(after, "cancelledInPeriod.byLabRejection")).isEqualTo(1);
    assertThat(number(after, "cancelledInPeriod.byCustomer")).isEqualTo(1);
    assertThat(number(after, "cancelledInPeriod.bySystem")).isEqualTo(2);
    assertThat(JsonPath.<Double>read(after, "$.orders.onTimeRate")).isEqualTo(0.5);
    assertThat(JsonPath.<Double>read(after, "$.orders.averageTurnaroundHours")).isEqualTo(66.0);
    assertThat(JsonPath.<List<String>>read(after, "$.orders.topLabs[*].name"))
        .containsExactly("Lab A", "Lab B");
    assertThat(JsonPath.<List<Integer>>read(after, "$.orders.topLabs[*].closedOrders"))
        .containsExactly(2, 1);
    assertThat(JsonPath.<Map<String, Object>>read(after, "$").keySet())
        .containsExactly("from", "to", "orders", "generatedAt");

    // Tháng 2 chỉ có một đơn tới hạn: dưới 3 đơn thì onTimeRate null.
    String next = overview(FEBRUARY);
    assertThat(number(next, "closedInPeriod")).isEqualTo(1);
    assertThat(number(next, "createdInPeriod")).isEqualTo(1);
    assertThat(JsonPath.<Double>read(next, "$.orders.onTimeRate")).isNull();
    assertThat(JsonPath.<Double>read(next, "$.orders.averageTurnaroundHours")).isEqualTo(24.0);
  }

  @Test
  @DisplayName("A5 UC56 kỳ không có đơn: số 0, onTimeRate và averageTurnaroundHours null, topLabs rỗng")
  void emptyPeriod() throws Exception {
    String body = overview("?from=2020-02-01T00:00:00Z&to=2020-03-01T00:00:00Z");
    assertThat(number(body, "createdInPeriod")).isZero();
    assertThat(number(body, "cancelledInPeriod.total")).isZero();
    assertThat(JsonPath.<Object>read(body, "$.orders.onTimeRate")).isNull();
    assertThat(JsonPath.<Object>read(body, "$.orders.averageTurnaroundHours")).isNull();
    assertThat(JsonPath.<List<Object>>read(body, "$.orders.topLabs")).isEmpty();
  }

  @Test
  @DisplayName("A5 UC56 topLabs tối đa 5 lab")
  void topLabsLimit() throws Exception {
    for (int i = 0; i < 6; i++) {
      long lab =
          fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), "Lab " + i);
      closed(lab, "2021-01-05T00:00:00Z", "2021-01-06T00:00:00Z", "2021-01-06T00:00:00Z");
    }
    assertThat(JsonPath.<List<Object>>read(overview(JANUARY), "$.orders.topLabs")).hasSize(5);
  }

  @Test
  @DisplayName("A5 UC56 không gửi tham số: 30 ngày gần nhất, to = generatedAt")
  void defaultPeriod() throws Exception {
    String body = overview("");
    Instant from = Instant.parse(JsonPath.read(body, "$.from"));
    Instant to = Instant.parse(JsonPath.read(body, "$.to"));
    assertThat(Duration.between(from, to)).isEqualTo(Duration.ofDays(30));
    assertThat(JsonPath.<String>read(body, "$.generatedAt"))
        .isEqualTo(JsonPath.<String>read(body, "$.to"));
  }

  @ParameterizedTest
  @DisplayName("A5 UC56 kỳ dài hơn 366 ngày hoặc from > to → 400")
  @CsvSource({
    "2024-01-01T00:00:00Z, 2025-01-01T00:00:01Z",
    "2025-01-02T00:00:00Z, 2025-01-01T00:00:00Z",
    "2025-01-02, 2025-01-03T00:00:00Z"
  })
  void invalidPeriod(String from, String to) throws Exception {
    mockMvc
        .perform(
            get(PATH)
                .param("from", from)
                .param("to", to)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("from"));
  }

  @Test
  @DisplayName("A5 UC56 kỳ đúng 366 ngày được chấp nhận")
  void longestPeriod() throws Exception {
    overview("?from=2024-01-01T00:00:00Z&to=2025-01-01T00:00:00Z");
  }

  @ParameterizedTest
  @DisplayName("A5 UC56 role khác Admin → 403, chưa đăng nhập → 401")
  @EnumSource(value = UserAccountRole.class, mode = EnumSource.Mode.EXCLUDE, names = "ADMIN")
  void access(UserAccountRole role) throws Exception {
    mockMvc
        .perform(
            get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(fixture.createAccount(role))))
        .andExpect(status().isForbidden());
    mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  // --- helpers ---

  private String overview(String query) throws Exception {
    String[] body = new String[1];
    long statements =
        SqlStatementCounter.count(
            () ->
                body[0] =
                    mockMvc
                        .perform(
                            get(PATH + query).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8));
    LoggerFactory.getLogger(getClass()).info("A5 overview query count: {}", statements);
    return body[0];
  }

  private static int number(String body, String field) {
    return JsonPath.<Integer>read(body, "$.orders." + field);
  }

  private void closed(long labId, String deliveredAt, String promisedReturnAt, String closedAt) {
    Map<String, Object> values = dates("2021-01-03T00:00:00Z", promisedReturnAt, deliveredAt);
    values.put("closed_at", at(closedAt));
    insert(labId, "CLOSED", values);
  }

  private static Map<String, Object> dates(
      String acceptedAt, String promisedReturnAt, String deliveredAt) {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("accepted_at", at(acceptedAt));
    values.put("promised_return_at", at(promisedReturnAt));
    values.put("machine_assignment_confirmed_at", at(acceptedAt));
    values.put("delivered_at", deliveredAt == null ? null : at(deliveredAt));
    return values;
  }

  private static Map<String, Object> cancelled(Long byAccountId) {
    Map<String, Object> values = new LinkedHashMap<>();
    values.put("cancelled_at", at("2021-01-04T00:00:00Z"));
    values.put("cancellation_reason", "Lý do huỷ của test.");
    values.put("cancelled_by_account_id", byAccountId);
    return values;
  }

  private static Timestamp at(String instant) {
    return Timestamp.from(Instant.parse(instant));
  }

  /** Chèn đơn tạo ngày 02/01/2021; {@code values} là các cột riêng của từng ca. */
  private void insert(long labId, String status, Map<String, Object> values) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("order_code", "KPI" + UUID.randomUUID().toString().substring(0, 13));
    row.put("idempotency_key", UUID.randomUUID());
    row.put("photographer_account_id", photographer.getId());
    row.put("film_lab_id", labId);
    row.put("status", status);
    row.put("service_tier", "STANDARD");
    row.put("film_handover_method", "SELF_DROP_OFF");
    row.put("payment_method", "PAY_AT_LAB");
    row.put("estimated_total_vnd", 100_000);
    row.put("expected_return_at", at("2021-01-06T00:00:00Z"));
    row.put("created_at", at("2021-01-02T00:00:00Z"));
    row.putAll(values);
    jdbcTemplate.update(
        "INSERT INTO service_orders ("
            + String.join(", ", row.keySet())
            + ") VALUES ("
            + String.join(", ", row.keySet().stream().map(column -> "?").toList())
            + ")",
        row.values().toArray());
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
