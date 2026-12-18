package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * N-11: {@code GET /api/v1/admin/orders}. Đơn chèn thẳng bằng SQL để đủ trạng thái và mốc thời gian;
 * mọi truy vấn lọc theo lab của test vì schema test dùng chung.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminOrderListIntegrationTest {

  private static final String PATH = "/api/v1/admin/orders";
  private static final Instant NOW = Instant.now();

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount admin;
  private UserAccount photographer;
  private long labId;
  private long packageId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), "Lab Admin Xem");
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM film_rolls WHERE service_package_id IN"
            + " (SELECT id FROM service_packages WHERE film_lab_id = ?)",
        labId);
    jdbcTemplate.update(
        "DELETE FROM service_orders WHERE photographer_account_id = ?", photographer.getId());
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  @Test
  @DisplayName("N-11 UC56 một dòng đủ trường; mặc định mới nhất trước, 20 dòng")
  void summaryFieldsAndDefaultOrder() throws Exception {
    long older = insertOrder(photographer, labId, "AWAITING_FILM", 3, null);
    long newer = insertOrder(photographer, labId, "IN_PROCESSING", 1, NOW.minusSeconds(3600));
    insertRolls(newer, 2);

    search("labId=" + labId)
        .andExpect(jsonPath("$.size").value(20))
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer))
        .andExpect(jsonPath("$.content[0].orderCode").value(code(newer)))
        .andExpect(jsonPath("$.content[0].status").value("IN_PROCESSING"))
        .andExpect(jsonPath("$.content[0].lab.id").value(labId))
        .andExpect(jsonPath("$.content[0].lab.name").value("Lab Admin Xem"))
        .andExpect(jsonPath("$.content[0].photographer.accountId").value(photographer.getId()))
        .andExpect(jsonPath("$.content[0].photographer.displayName").value("Lab Tester"))
        .andExpect(jsonPath("$.content[0].photographer.email").value(photographer.getEmail()))
        .andExpect(jsonPath("$.content[0].paymentMethod").value("PAY_AT_LAB"))
        .andExpect(jsonPath("$.content[0].serviceTier").value("STANDARD"))
        .andExpect(jsonPath("$.content[0].rollCount").value(2))
        .andExpect(jsonPath("$.content[0].estimatedTotalVnd").value(100_000))
        .andExpect(jsonPath("$.content[0].overdue").value(true))
        .andExpect(jsonPath("$.content[1].id").value(older))
        .andExpect(jsonPath("$.content[1].rollCount").value(0))
        .andExpect(jsonPath("$.content[1].finalTotalVnd").isEmpty())
        .andExpect(jsonPath("$.content[1].promisedReturnAt").isEmpty())
        .andExpect(jsonPath("$.content[1].overdue").value(false));
  }

  @Test
  @DisplayName("N-11 UC56 lọc status nhiều giá trị (lặp tham số hoặc dấu phẩy) và labId")
  void filterByStatusAndLab() throws Exception {
    long film = insertOrder(photographer, labId, "AWAITING_FILM", 2, null);
    long closed = insertOrder(photographer, labId, "CLOSED", 1, NOW);
    insertOrder(photographer, labId, "AWAITING_TOP_UP", 1, NOW);
    long otherLab =
        fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), "Lab Khác");
    insertOrder(photographer, otherLab, "CLOSED", 1, NOW);

    assertThat(ids("labId=" + labId + "&status=CLOSED&status=AWAITING_FILM"))
        .containsExactly(closed, film);
    assertThat(ids("labId=" + labId + "&status=CLOSED,AWAITING_FILM"))
        .containsExactly(closed, film);
    assertThat(ids("labId=" + labId + "&status=CLOSED")).containsExactly(closed);
    assertThat(ids("labId=" + labId + "&status=&q=&sort=")).hasSize(3);
  }

  @Test
  @DisplayName("N-11 UC56 q tìm theo mã đơn, email, tên; không phân biệt hoa thường; % không phải wildcard")
  void filterByKeyword() throws Exception {
    long mine = insertOrder(photographer, labId, "AWAITING_FILM", 1, null);
    UserAccount other = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    jdbcTemplate.update(
        "UPDATE user_accounts SET full_name = 'TRẦN Thị Bình' WHERE id = ?", other.getId());
    long theirs = insertOrder(other, labId, "AWAITING_FILM", 1, null);
    String lab = "&labId=" + labId;

    assertThat(idsOf(mockMvc.perform(request(admin).param("q", code(mine).toLowerCase()))))
        .containsExactly(mine);
    assertThat(
            idsOf(
                mockMvc.perform(
                    request(admin).param("q", photographer.getEmail().toUpperCase()))))
        .containsExactly(mine);
    assertThat(
            idsOf(
                mockMvc.perform(
                    request(admin).param("q", " trần thị ").param("labId", "" + labId))))
        .containsExactly(theirs);
    assertThat(idsOf(mockMvc.perform(request(admin).param("q", "%%")))).isEmpty();
    assertThat(ids("q=IT" + lab)).hasSize(2);
  }

  @Test
  @DisplayName("N-11 UC56 from tính cả mốc, to không tính mốc")
  void filterByCreatedAt() throws Exception {
    Instant day = Instant.parse("2021-03-10T00:00:00Z");
    long first = insertOrder(photographer, labId, "AWAITING_FILM", 1, null);
    long second = insertOrder(photographer, labId, "AWAITING_FILM", 1, null);
    setCreatedAt(first, day);
    setCreatedAt(second, day.plus(Duration.ofDays(1)));
    String lab = "labId=" + labId;

    assertThat(ids(lab + "&from=2021-03-10T00:00:00Z&to=2021-03-11T00:00:00Z"))
        .containsExactly(first);
    assertThat(ids(lab + "&from=2021-03-10T00:00:01Z")).containsExactly(second);
    assertThat(ids(lab + "&to=2021-03-11T00:00:01Z")).containsExactly(second, first);
    assertThat(
            idsOf(
                mockMvc.perform(
                    request(admin)
                        .param("labId", "" + labId)
                        .param("to", "2021-03-10T07:00:01+07:00"))))
        .containsExactly(first);
  }

  @Test
  @DisplayName("N-11 UC56 overdueOnly chỉ lấy đơn đang xử lý / chờ xếp lịch quá hẹn; sort theo ngày hẹn")
  void overdueOnlyAndSort() throws Exception {
    Instant late = NOW.minus(Duration.ofHours(1));
    Instant later = NOW.minus(Duration.ofDays(2));
    long processing = insertOrder(photographer, labId, "IN_PROCESSING", 5, late);
    long assigning = insertOrder(photographer, labId, "AWAITING_MACHINE_ASSIGNMENT", 4, later);
    long onTrack =
        insertOrder(photographer, labId, "IN_PROCESSING", 3, NOW.plus(Duration.ofDays(1)));
    long closed = insertOrder(photographer, labId, "CLOSED", 2, NOW.minus(Duration.ofDays(3)));
    long noDate = insertOrder(photographer, labId, "AWAITING_FILM", 1, null);
    String lab = "labId=" + labId;

    assertThat(ids(lab + "&overdueOnly=true")).containsExactly(assigning, processing);
    assertThat(ids(lab + "&sort=promisedReturnAt"))
        .containsExactly(closed, assigning, processing, onTrack, noDate);
    assertThat(ids(lab + "&sort=createdAt&overdueOnly=false"))
        .containsExactly(noDate, closed, onTrack, assigning, processing);
    search(lab + "&size=2&page=2")
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalPages").value(3))
        .andExpect(jsonPath("$.hasNext").value(false));
  }

  @ParameterizedTest(name = "{0}={1}")
  @DisplayName("N-11 UC56 tham số sai → 400 VALIDATION_ERROR, nêu đúng trường")
  @CsvSource({
    "size, 101",
    "size, 0",
    "page, -1",
    "q, a",
    "q, ' a '",
    "labId, 0",
    "sort, orderCode",
    "status, UNKNOWN",
    "from, 2026-12-01",
    "from, +900000-01-01T00:00:00Z",
  })
  void invalidParameter(String name, String value) throws Exception {
    mockMvc
        .perform(request(admin).param(name, value))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value(name));
  }

  @Test
  @DisplayName("N-11 UC56 from > to → 400; q có ký tự NUL → 400")
  void invalidCombination() throws Exception {
    mockMvc
        .perform(
            request(admin)
                .param("from", "2026-12-02T00:00:00Z")
                .param("to", "2026-12-01T00:00:00Z"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("from"));
    mockMvc.perform(request(admin).param("q", "ab\0c")).andExpect(status().isBadRequest());
  }

  @ParameterizedTest
  @DisplayName("N-11 UC56 chỉ Admin xem được danh sách và cây tiến trình: role khác → 403")
  @EnumSource(
      value = UserAccountRole.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = "ADMIN")
  void otherRolesForbidden(UserAccountRole role) throws Exception {
    UserAccount account = fixture.createAccount(role);
    mockMvc.perform(request(account)).andExpect(status().isForbidden());
    mockMvc
        .perform(get(PATH + "/1/progress").header(HttpHeaders.AUTHORIZATION, bearer(account)))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("N-11 UC56 chưa đăng nhập → 401")
  void anonymous() throws Exception {
    mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    mockMvc.perform(get(PATH + "/1/progress")).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("N-11 UC56 trang 20 đơn dùng số câu truy vấn bằng trang 1 đơn")
  void queriesDoNotGrowWithOrders() throws Exception {
    for (int i = 0; i < 20; i++) {
      insertRolls(insertOrder(photographer, labId, "IN_PROCESSING", 1, NOW), 2);
    }
    long one = SqlStatementCounter.count(() -> search("size=1&labId=" + labId));
    long twenty =
        SqlStatementCounter.count(
            () ->
                search("size=20&labId=" + labId)
                    .andExpect(jsonPath("$.content.length()").value(20)));

    assertThat(one).isPositive();
    assertThat(twenty).isEqualTo(one);
    LoggerFactory.getLogger(getClass()).info("N-11 admin order list query count: {}", one);
  }

  // --- helpers ---

  private MockHttpServletRequestBuilder request(
      UserAccount account) {
    return get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(account));
  }

  private ResultActions search(String query) throws Exception {
    return mockMvc
        .perform(
            get(PATH + "?" + query).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk());
  }

  private List<Long> ids(String query) throws Exception {
    return idsOf(search(query));
  }

  private static List<Long> idsOf(ResultActions result) throws Exception {
    String body =
        result
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return JsonPath.<List<Number>>read(body, "$.content[*].id").stream()
        .map(Number::longValue)
        .toList();
  }

  /** Đơn tạo cách đây {@code daysAgo} ngày. */
  private long insertOrder(
      UserAccount customer, long filmLabId, String status, int daysAgo, Instant promisedReturnAt) {
    Timestamp promised = promisedReturnAt == null ? null : Timestamp.from(promisedReturnAt);
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders
            (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
             service_tier, film_handover_method, payment_method, estimated_total_vnd,
             expected_return_at, promised_return_at, machine_assignment_confirmed_at, created_at)
        VALUES (?, ?, ?, ?, ?, 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000,
                now(), ?, ?, now() - ? * interval '1 day')
        RETURNING id
        """,
        Long.class,
        "IT" + UUID.randomUUID().toString().substring(0, 13).toUpperCase(),
        UUID.randomUUID(),
        customer.getId(),
        filmLabId,
        status,
        promised,
        promised,
        daysAgo);
  }

  private void insertRolls(long orderId, int count) {
    for (int i = 1; i <= count; i++) {
      jdbcTemplate.update(
          """
          INSERT INTO film_rolls
              (service_order_id, roll_sequence, film_stock_name_text, film_format_id,
               film_process_id, service_package_id, exposure_count, unit_price_vnd)
          VALUES (?, ?, 'Phim thử', ?, ?, ?, 36, 80000)
          """,
          orderId,
          i,
          fixture.catalogId("film_formats", "135"),
          fixture.catalogId("film_processes", "C41"),
          packageId);
    }
  }

  private void setCreatedAt(long orderId, Instant at) {
    jdbcTemplate.update(
        "UPDATE service_orders SET created_at = ? WHERE id = ?", Timestamp.from(at), orderId);
  }

  private String code(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
