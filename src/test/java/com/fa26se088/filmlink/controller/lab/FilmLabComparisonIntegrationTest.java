package com.fa26se088.filmlink.controller.lab;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-02 (UC17, BR-34, BR-43): {@code GET /api/v1/public/film-labs/compare} trên DB thật (schema
 * test), không token. Toạ độ quanh điểm gốc riêng của lớp này (16.0544, 108.2022); lệch vĩ độ
 * 0.008993° ≈ 1 km.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FilmLabComparisonIntegrationTest {

  private static final String PATH = "/api/v1/public/film-labs/compare";
  private static final String ORIGIN_LAT = "16.054400";
  private static final String ORIGIN_LNG = "108.202200";

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
  }

  @AfterEach
  void cleanUp() {
    for (Long labId : labIds) {
      String orders = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
      jdbcTemplate.update("DELETE FROM lab_reviews WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orders + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM print_price_tiers WHERE film_lab_id = ?", labId);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName("TC-F07-02 so sánh 4 lab → 400 tối đa 3 lab")
  void tcF0702_compareFourLabs_rejected() throws Exception {
    long a = visibleLab("So Sánh A", 1);
    long b = visibleLab("So Sánh B", 2);
    long c = visibleLab("So Sánh C", 3);
    long d = visibleLab("So Sánh D", 4);

    mockMvc
        .perform(get(PATH).param("ids", a + "," + b + "," + c + "," + d))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.detail").value("Chỉ so sánh tối đa 3 Film Lab."))
        .andExpect(jsonPath("$.messageCode", nullValue()))
        .andExpect(jsonPath("$.errors[0].field").value("ids"))
        .andExpect(jsonPath("$.labs").doesNotExist());
  }

  /**
   * 3 lab gửi theo thứ tự C, A, B → response đúng thứ tự đó. A có 2 cặp (120 E-6 rẻ nhất 150.000
   * trong 2 gói, 135 C-41), có bảng giá in, 2 review (5 và 4 sao), 3 đơn đã tới hạn (2 đúng hạn).
   */
  @Test
  @DisplayName("B1-02 so sánh 3 lab → 200 đúng thứ tự ids, đủ khổ / quy trình / giá / in / rating / đúng hạn")
  void compareThreeLabs_keepsOrderAndDetails() throws Exception {
    long a = labAt("So Sánh A", 2);
    fixture.insertPackage(a, "E-6 120 thường", "DEVELOPING", "E6", "120", 180_000, "ON_SALE");
    fixture.insertPackage(a, "E-6 120 rẻ", "DEVELOPING", "E6", "120", 150_000, "ON_SALE");
    fixture.insertPackage(a, "C-41 135", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    jdbcTemplate.update(
        "INSERT INTO print_price_tiers (film_lab_id, print_size_id, min_quantity, unit_price_vnd)"
            + " VALUES (?, ?, 1, 5000)",
        a,
        fixture.catalogId("print_sizes", "4R"));
    UserAccount photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    long order1 = closedOrder(photographer, a, "-10 days", "-11 days");
    long order2 = closedOrder(photographer, a, "-20 days", "-19 days");
    closedOrder(photographer, a, "-30 days", "-31 days");
    insertReview(order1, a, photographer, 5);
    insertReview(order2, a, photographer, 4);

    long b = labAt("So Sánh B", 5);
    fixture.insertPackage(b, "B&W 135", "DEVELOPING", "BW", "135", 40_000, "ON_SALE");
    long c = labAt("So Sánh C", 1);
    fixture.insertPackage(c, "C-41 120", "DEVELOPING", "C41", "120", 70_000, "ON_SALE");

    mockMvc
        .perform(
            get(PATH)
                .param("ids", c + "," + a + "," + b)
                .param("lat", ORIGIN_LAT)
                .param("lng", ORIGIN_LNG))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labs", hasSize(3)))
        .andExpect(jsonPath("$.labs[0].id").value(c))
        .andExpect(jsonPath("$.labs[1].id").value(a))
        .andExpect(jsonPath("$.labs[2].id").value(b))
        .andExpect(jsonPath("$.labs[1].labName").value("So Sánh A"))
        .andExpect(jsonPath("$.labs[1].distanceKm").value(closeTo(2.0, 0.05)))
        .andExpect(jsonPath("$.labs[1].filmFormats", hasSize(2)))
        .andExpect(jsonPath("$.labs[1].filmProcesses", hasSize(2)))
        .andExpect(jsonPath("$.labs[1].offers", hasSize(2)))
        .andExpect(
            jsonPath("$.labs[1].offers[?(@.filmProcess.code == 'E6')].minPriceVnd")
                .value(org.hamcrest.Matchers.contains(150_000)))
        .andExpect(
            jsonPath("$.labs[1].offers[?(@.filmProcess.code == 'C41')].filmFormat.code")
                .value(org.hamcrest.Matchers.contains("135")))
        .andExpect(jsonPath("$.labs[1].printAvailable").value(true))
        .andExpect(jsonPath("$.labs[1].standardTurnaroundDaysMin").value(5))
        .andExpect(jsonPath("$.labs[1].expressCommitmentWorkingDays").isNumber())
        .andExpect(jsonPath("$.labs[1].averageRating").value(4.5))
        .andExpect(jsonPath("$.labs[1].reviewCount").value(2))
        .andExpect(jsonPath("$.labs[1].onTimeRate").value(closeTo(0.67, 0.001)))
        .andExpect(jsonPath("$.labs[1].acceptingOrders").value(true))
        .andExpect(jsonPath("$.labs[1].contactEmail").doesNotExist())
        .andExpect(jsonPath("$.labs[2].printAvailable").value(false))
        .andExpect(jsonPath("$.labs[2].averageRating", nullValue()))
        .andExpect(jsonPath("$.labs[2].reviewCount").value(0))
        .andExpect(jsonPath("$.labs[2].onTimeRate", nullValue()));
  }

  @Test
  @DisplayName("B1-02 so sánh không gửi toạ độ → distanceKm null")
  void compareWithoutCoordinates_distanceNull() throws Exception {
    long a = visibleLab("So Sánh A", 1);
    long b = visibleLab("So Sánh B", 2);

    mockMvc
        .perform(get(PATH).param("ids", a + "," + b))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labs[0].distanceKm", nullValue()))
        .andExpect(jsonPath("$.labs[1].distanceKm", nullValue()));
  }

  @Test
  @DisplayName("B1-02 so sánh 1 lab, id trùng, ids rỗng, chỉ gửi lat → 400 VALIDATION_ERROR")
  void compareInvalidIds_rejected() throws Exception {
    long a = visibleLab("So Sánh A", 1);
    long b = visibleLab("So Sánh B", 2);

    for (String ids : List.of(String.valueOf(a), a + "," + a, a + "," + b + "," + a)) {
      mockMvc
          .perform(get(PATH).param("ids", ids))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.errors[0].field").value("ids"));
    }
    mockMvc
        .perform(get(PATH))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    mockMvc
        .perform(get(PATH).param("ids", a + "," + b).param("lat", ORIGIN_LAT))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("lng"));
  }

  @Test
  @DisplayName("B1-02 so sánh có lab ẩn (BR-34) hoặc không tồn tại → 404 LAB_NOT_FOUND")
  void compareHiddenLab_returns404() throws Exception {
    long visible = visibleLab("So Sánh Hiện", 1);
    long notAccepting = visibleLab("So Sánh Tắt Nhận Đơn", 2);
    fixture.setAcceptingOrders(notAccepting, false);
    long onlyWithdrawn = labAt("So Sánh Hết Gói", 3);
    jdbcTemplate.update(
        "UPDATE service_packages SET status = 'WITHDRAWN' WHERE film_lab_id = ?", onlyWithdrawn);

    for (long hidden : List.of(notAccepting, onlyWithdrawn, Long.MAX_VALUE)) {
      mockMvc
          .perform(get(PATH).param("ids", visible + "," + hidden))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
    }
  }

  // --- helpers ---

  /** Lab hiển thị công khai (đủ máy, nhận đơn) có một gói C-41 135 giá 50.000. */
  private long visibleLab(String name, int km) {
    long labId = labAt(name, km);
    fixture.insertPackage(labId, "C-41 135", "DEVELOPING", "C41", "135", 50_000, "ON_SALE");
    return labId;
  }

  /** Lab đủ máy, đang nhận đơn, cách điểm gốc {@code km} về phía bắc; chưa có gói. */
  private long labAt(String name, int km) {
    long labId = fixture.createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), name);
    labIds.add(labId);
    String latitude =
        new BigDecimal(ORIGIN_LAT)
            .add(BigDecimal.valueOf(km * 0.008993))
            .setScale(6, RoundingMode.HALF_UP)
            .toPlainString();
    fixture.setCoordinates(labId, latitude, ORIGIN_LNG);
    fixture.insertReadyMachines(labId);
    fixture.setAcceptingOrders(labId, true);
    return labId;
  }

  /**
   * Đơn CLOSED đã có ngày hẹn ({@code promised}) và ngày bàn giao ({@code delivered}), dạng khoảng
   * cách so với hiện tại của PostgreSQL, ví dụ {@code "-10 days"}.
   */
  private long closedOrder(UserAccount photographer, long labId, String promised, String delivered) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders
            (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
             service_tier, film_handover_method, payment_method, estimated_total_vnd,
             expected_return_at, promised_return_at, machine_assignment_confirmed_at,
             delivered_at, closed_at)
        VALUES (?, ?, ?, ?, 'CLOSED', 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000,
                now() + CAST(? AS interval), now() + CAST(? AS interval), now() - interval '40 days',
                now() + CAST(? AS interval), now() + CAST(? AS interval))
        RETURNING id
        """,
        Long.class,
        "IT" + UUID.randomUUID().toString().substring(0, 12),
        UUID.randomUUID(),
        photographer.getId(),
        labId,
        promised,
        promised,
        delivered,
        delivered);
  }

  private void insertReview(long orderId, long labId, UserAccount author, int rating) {
    jdbcTemplate.update(
        "INSERT INTO lab_reviews (service_order_id, film_lab_id, author_account_id, rating, content)"
            + " VALUES (?, ?, ?, ?, 'Lab tráng phim đẹp, giao đúng hẹn, sẽ quay lại.')",
        orderId,
        labId,
        author.getId(),
        rating);
  }
}
