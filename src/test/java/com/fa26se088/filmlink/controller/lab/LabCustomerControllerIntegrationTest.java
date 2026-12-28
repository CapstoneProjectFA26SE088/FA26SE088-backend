package com.fa26se088.filmlink.controller.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.controller.order.SqlStatementCounter;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** H04, UC14 trên DB thật (schema test): khách hàng của lab và lịch sử đơn tại lab. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabCustomerControllerIntegrationTest {

  private static final String PATH = "/api/v1/lab/customers";
  private static final Instant DAY_1 = Instant.parse("2026-12-01T03:00:00Z");
  private static final Instant DAY_2 = Instant.parse("2026-12-02T03:00:00Z");
  private static final Instant DAY_3 = Instant.parse("2026-12-03T03:00:00Z");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount otherOwner;
  private UserAccount minhAnh;
  private long labId;
  private long otherLabId;
  private long packageId;
  private final List<Long> orderIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    labId = fixture.createLab(owner, "Lab Khách Hàng");
    otherLabId = fixture.createLab(otherOwner, "Lab Khác");
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 100_000, "ON_SALE");
    minhAnh = createCustomer("Minh Anh");
  }

  @AfterEach
  void cleanUp() {
    for (Long orderId : orderIds) {
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id = ?", orderId);
      jdbcTemplate.update("DELETE FROM service_orders WHERE id = ?", orderId);
    }
    fixture.cleanUp();
  }

  // --- GET /lab/customers ---

  @Test
  @DisplayName("UC14: số đơn, tổng tiền bỏ đơn huỷ, ngày đặt gần nhất; chỉ tính đơn tại lab này")
  void customers_countsAndTotals() throws Exception {
    long priced = insertOrder(labId, minhAnh, DAY_1, "0901111111");
    lockPrice(priced, 250_000);
    insertOrder(labId, minhAnh, DAY_2, "0902222222");
    cancel(insertOrder(labId, minhAnh, DAY_3, "0903333333"));
    insertOrder(otherLabId, minhAnh, DAY_3.plusSeconds(60), "0909999999");

    // 250.000 (giá chốt) + 100.000 (giá tạm tính); đơn huỷ không cộng tiền.
    customers("")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].accountId").value(minhAnh.getId()))
        .andExpect(jsonPath("$.content[0].displayName").value("Minh Anh"))
        .andExpect(jsonPath("$.content[0].orderCount").value(3))
        .andExpect(jsonPath("$.content[0].totalServiceValueVnd").value(350_000))
        .andExpect(jsonPath("$.content[0].lastOrderAt").value(DAY_3.toString()))
        .andExpect(jsonPath("$.content[0].accountLocked").value(false))
        .andExpect(jsonPath("$.content[0].contactPhone").value("0903333333"));
  }

  @Test
  @DisplayName("UC14, BR-44: số điện thoại từ đơn gần nhất, không lấy từ hồ sơ; không có email")
  void customers_phoneFromLatestOrder_noEmail() throws Exception {
    jdbcTemplate.update(
        "UPDATE user_accounts SET phone_number = '0988888888' WHERE id = ?", minhAnh.getId());
    insertOrder(labId, minhAnh, DAY_1, "0901111111");
    insertOrder(labId, minhAnh, DAY_2, "0902222222");

    customers("")
        .andExpect(jsonPath("$.content[0].contactPhone").value("0902222222"))
        .andExpect(content().string(not(containsString("0988888888"))))
        .andExpect(content().string(not(containsString("email"))))
        .andExpect(content().string(not(containsString(minhAnh.getEmail()))));

    insertOrder(labId, minhAnh, DAY_3, null);
    customers("").andExpect(jsonPath("$.content[0].contactPhone").value(nullValue()));
    orders(minhAnh.getId(), "").andExpect(content().string(not(containsString("email"))));
  }

  @Test
  @DisplayName("UC14: tìm theo tên hoặc mã đơn; số liệu của khách vẫn tính trên mọi đơn")
  void customers_search() throws Exception {
    insertOrder(labId, minhAnh, DAY_1, null);
    long second = insertOrder(labId, minhAnh, DAY_2, null);
    UserAccount quocBao = createCustomer("Quốc Bảo");
    insertOrder(labId, quocBao, DAY_3, null);
    long elsewhere = insertOrder(otherLabId, quocBao, DAY_3, null);

    customers("minh a")
        .andExpect(jsonPath("$.content[*].displayName").value(contains("Minh Anh")));
    customers("QUỐC").andExpect(jsonPath("$.content[*].displayName").value(contains("Quốc Bảo")));
    customers(orderCode(second).toLowerCase())
        .andExpect(jsonPath("$.content[*].displayName").value(contains("Minh Anh")))
        .andExpect(jsonPath("$.content[0].orderCount").value(2))
        .andExpect(jsonPath("$.content[0].totalServiceValueVnd").value(200_000));
    // Mã đơn của khách ở lab khác không tìm ra ở lab này.
    customers(orderCode(elsewhere)).andExpect(jsonPath("$.content", hasSize(0)));
    customers("%%").andExpect(jsonPath("$.content", hasSize(0)));
    customers("   ").andExpect(jsonPath("$.content", hasSize(2)));
  }

  @Test
  @DisplayName("UC14: đơn gần nhất trước, phân trang; tài khoản bị khoá vẫn hiện")
  void customers_sortPagingAndLocked() throws Exception {
    insertOrder(labId, minhAnh, DAY_2, null);
    UserAccount oldest = createCustomer("Khách Cũ");
    insertOrder(labId, oldest, DAY_1, null);
    UserAccount locked = createCustomer("Khách Bị Khoá");
    insertOrder(labId, locked, DAY_3, null);
    jdbcTemplate.update(
        "UPDATE user_accounts SET status = 'LOCKED', lock_reason = 'Vi phạm điều khoản nhiều lần',"
            + " locked_at = now() WHERE id = ?",
        locked.getId());

    customers("")
        .andExpect(
            jsonPath("$.content[*].displayName")
                .value(contains("Khách Bị Khoá", "Minh Anh", "Khách Cũ")))
        .andExpect(jsonPath("$.content[*].accountLocked").value(contains(true, false, false)));
    call(PATH + "?page=1&size=2", owner)
        .andExpect(jsonPath("$.content[*].displayName").value(contains("Khách Cũ")))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.hasNext").value(false));
  }

  // --- GET /lab/customers/{accountId}/orders ---

  @Test
  @DisplayName("UC14: lịch sử đơn tại lab này, mới nhất trước, gồm cả đơn đã huỷ")
  void orders_historyAtThisLab() throws Exception {
    long first = insertOrder(labId, minhAnh, DAY_1, null);
    lockPrice(first, 250_000);
    insertRoll(first, 1);
    insertRoll(first, 2);
    long cancelled = insertOrder(labId, minhAnh, DAY_2, null);
    cancel(cancelled);
    insertOrder(otherLabId, minhAnh, DAY_3, null);

    orders(minhAnh.getId(), "")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(
            jsonPath("$.content[*].orderId").value(contains((int) cancelled, (int) first)))
        .andExpect(jsonPath("$.content[*].status").value(contains("CANCELLED", "AWAITING_FILM")))
        .andExpect(jsonPath("$.content[*].rollCount").value(contains(0, 2)))
        .andExpect(jsonPath("$.content[*].totalVnd").value(contains(100_000, 250_000)))
        .andExpect(jsonPath("$.content[1].orderCode").value(orderCode(first)))
        .andExpect(jsonPath("$.content[1].createdAt").value(DAY_1.toString()));
    orders(minhAnh.getId(), "?page=1&size=1")
        .andExpect(jsonPath("$.content[*].orderId").value(contains((int) first)));
  }

  // --- quyền ---

  @Test
  @DisplayName("UC14, BR-44: lab khác không thấy khách của lab này; khách không thuộc lab → 404")
  void otherLab_doesNotSeeCustomers() throws Exception {
    insertOrder(labId, minhAnh, DAY_1, null);

    call(PATH, otherOwner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)))
        .andExpect(jsonPath("$.totalElements").value(0));
    for (long accountId : new long[] {minhAnh.getId(), Long.MAX_VALUE}) {
      call(PATH + "/" + accountId + "/orders", otherOwner)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("LAB_CUSTOMER_NOT_FOUND"));
    }
  }

  @Test
  @DisplayName("UC14, CR-14: chưa đăng nhập 401, Photographer 403, chủ lab chưa có lab 404")
  void access() throws Exception {
    UserAccount ownerWithoutLab = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    for (String path : List.of(PATH, PATH + "/" + minhAnh.getId() + "/orders")) {
      mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
      call(path, minhAnh).andExpect(status().isForbidden());
      call(path, ownerWithoutLab)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
    }
  }

  // --- dữ liệu biên ---

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"?q=a", "?q=%20a%20", "?page=1000001", "/abc/orders"})
  @DisplayName("UC14: từ khoá quá ngắn, số trang quá lớn, mã khách sai → 400 VALIDATION_ERROR")
  void invalidInput_returns400(String suffix) throws Exception {
    call(PATH + suffix, owner)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  @Test
  @DisplayName("UC14: từ khoá 100 ký tự được nhận, 101 ký tự → 400")
  void queryLength() throws Exception {
    customers("a".repeat(100)).andExpect(status().isOk());
    customers("a".repeat(101)).andExpect(status().isBadRequest());
  }

  // --- số câu truy vấn ---

  @Test
  @DisplayName("UC14: số câu truy vấn không tăng theo số khách hay số đơn")
  void queryCount_doesNotGrow() throws Exception {
    insertOrder(labId, minhAnh, DAY_1, null);
    long oneCustomer = SqlStatementCounter.count(() -> customers(""));
    long oneOrder = SqlStatementCounter.count(() -> orders(minhAnh.getId(), ""));

    for (int i = 0; i < 5; i++) {
      insertOrder(labId, createCustomer("Khách " + i), DAY_2, null);
      insertRoll(insertOrder(labId, minhAnh, DAY_2, null), 1);
    }

    assertThat(oneCustomer).isPositive();
    assertThat(SqlStatementCounter.count(() -> customers(""))).isEqualTo(oneCustomer);
    assertThat(SqlStatementCounter.count(() -> orders(minhAnh.getId(), ""))).isEqualTo(oneOrder);
  }

  // --- helpers ---

  private ResultActions customers(String q) throws Exception {
    return mockMvc.perform(
        get(PATH).param("q", q).header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private ResultActions orders(long accountId, String query) throws Exception {
    return call(PATH + "/" + accountId + "/orders" + query, owner);
  }

  private ResultActions call(String path, UserAccount account) throws Exception {
    return mockMvc.perform(
        get(URI.create(path)).header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private UserAccount createCustomer(String fullName) {
    UserAccount account = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    jdbcTemplate.update(
        "UPDATE user_accounts SET full_name = ? WHERE id = ?", fullName, account.getId());
    return account;
  }

  /** Đơn tự mang phim tới lab, giá tạm tính 100.000 đồng, chưa chốt giá. */
  private long insertOrder(long filmLabId, UserAccount customer, Instant createdAt, String phone) {
    long id =
        jdbcTemplate.queryForObject(
            "INSERT INTO service_orders (order_code, idempotency_key, photographer_account_id,"
                + " film_lab_id, status, service_tier, film_handover_method, payment_method,"
                + " customer_phone, estimated_total_vnd, expected_return_at, created_at)"
                + " VALUES (?, ?, ?, ?, 'AWAITING_FILM', 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB',"
                + " ?, 100000, ?, ?) RETURNING id",
            Long.class,
            "H04" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
            UUID.randomUUID(),
            customer.getId(),
            filmLabId,
            phone,
            Timestamp.from(createdAt.plusSeconds(864_000)),
            Timestamp.from(createdAt));
    orderIds.add(id);
    return id;
  }

  private void lockPrice(long orderId, long finalTotalVnd) {
    jdbcTemplate.update(
        "UPDATE service_orders SET final_total_vnd = ?, price_locked_at = now() WHERE id = ?",
        finalTotalVnd,
        orderId);
  }

  private void cancel(long orderId) {
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'CANCELLED', cancelled_at = now(),"
            + " cancellation_reason = 'Khách đổi ý' WHERE id = ?",
        orderId);
  }

  private void insertRoll(long orderId, int sequence) {
    jdbcTemplate.update(
        "INSERT INTO film_rolls (service_order_id, roll_sequence, film_stock_name_text,"
            + " film_format_id, film_process_id, service_package_id, exposure_count,"
            + " unit_price_vnd) VALUES (?, ?, 'Kodak Gold 200', ?, ?, ?, 36, 100000)",
        orderId,
        sequence,
        fixture.catalogId("film_formats", "135"),
        fixture.catalogId("film_processes", "C41"),
        packageId);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }
}
