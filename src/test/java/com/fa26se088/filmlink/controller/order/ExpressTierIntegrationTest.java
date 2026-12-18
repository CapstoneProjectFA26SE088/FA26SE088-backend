package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B3 (BR-61, BR-63, UH-54) trên DB thật (schema test), engine xếp lịch thật.
 *
 * <p>Lab mở cửa 8:00–16:00 cả 7 ngày; máy tráng 2 cuộn/giờ, máy scan 72 kiểu/giờ → 16 cuộn/ngày.
 * Phần Express 25% → 4 cuộn Express và 12 cuộn Standard mỗi ngày. Cam kết Express 2 ngày làm việc,
 * phụ phí 20%. Ngày nghỉ của lab đặt theo ngày hôm nay (giờ Việt Nam) nên test chạy ngày nào cũng
 * được.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExpressTierIntegrationTest {

  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final String ORDERS = "/api/v1/orders";
  private static final String QUOTE = ORDERS + "/quote";
  private static final String LAB_ORDERS = "/api/v1/lab/orders";
  private static final String SETTINGS = "/api/v1/film-labs/me/scheduling-settings";
  private static final String PUBLIC_LABS = "/api/v1/public/film-labs";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long scanId;
  private long format135Id;
  private long processC41Id;
  private LocalDate today;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    format135Id = fixture.catalogId("film_formats", "135");
    processC41Id = fixture.catalogId("film_processes", "C41");
    today = LocalDate.now(VIETNAM);

    labId = createLab(owner, "Lab Express");
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.insertScanOption(packageId, "L", 50_000);
    scanId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            packageId);
    insertMachine("PROCESSOR", 2);
    insertMachine("SCANNER", 72);
    for (int day = 1; day <= 7; day++) {
      jdbcTemplate.update(
          "INSERT INTO film_lab_opening_hours (film_lab_id, day_of_week, is_closed, opens_at,"
              + " closes_at) VALUES (?, ?, false, '08:00', '16:00')",
          labId,
          day);
    }
    jdbcTemplate.update(
        "UPDATE film_labs SET express_surcharge_percent = 20, express_daily_cap_percent = 25,"
            + " express_commitment_working_days = 2 WHERE id = ?",
        labId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "(SELECT id FROM service_orders WHERE film_lab_id = " + id + ")";
      String handoverIds =
          "(SELECT id FROM film_handovers WHERE service_order_id IN " + orderIds + ")";
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM film_handover_photos WHERE film_handover_id IN " + handoverIds,
              String.class)
          .forEach(storageClient::delete);
      transactionTemplate.executeWithoutResult(
          tx -> {
            List<String> appendOnly =
                List.of("processing_stage_records", "film_handover_photos", "film_handovers");
            appendOnly.forEach(table -> toggleAppendOnly(table, "DISABLE"));
            jdbcTemplate.update(
                "DELETE FROM processing_stage_records WHERE service_order_id IN " + orderIds);
            jdbcTemplate.update(
                "DELETE FROM film_handover_photos WHERE film_handover_id IN " + handoverIds);
            jdbcTemplate.update("DELETE FROM film_handovers WHERE service_order_id IN " + orderIds);
            appendOnly.forEach(table -> toggleAppendOnly(table, "ENABLE"));
          });
      jdbcTemplate.update("DELETE FROM order_capacity_allocations WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM order_print_lines WHERE service_order_id IN " + orderIds);
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN " + orderIds);
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM print_price_tiers WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Cấu hình lab (UC13, UC68) ---

  @Test
  @DisplayName("BR-63 UC13 lab đặt expressSurchargePercent 0..100; không gửi thì giữ giá trị cũ")
  void settings_acceptRangeAndKeepWhenOmitted() throws Exception {
    for (int percent : new int[] {0, 100, 35}) {
      updateSettings(",\"expressSurchargePercent\":" + percent)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.expressSurchargePercent").value(percent));
      assertThat(surchargePercentInDb()).isEqualTo(percent);
    }

    updateSettings("")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.expressSurchargePercent").value(35));
    assertThat(surchargePercentInDb()).isEqualTo(35);

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'LAB_SCHEDULING_SETTINGS_UPDATED'"
                    + " AND target_id = ? AND before_data ->> 'expressSurchargePercent' = '100'"
                    + " AND after_data ->> 'expressSurchargePercent' = '35'",
                Integer.class,
                labId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("BR-63 UC13 expressSurchargePercent 101 hoặc -1 -> 400, không đổi cấu hình")
  void settings_outOfRange_returns400() throws Exception {
    for (int percent : new int[] {101, -1}) {
      updateSettings(",\"expressSurchargePercent\":" + percent)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
          .andExpect(jsonPath("$.errors[0].field").value("expressSurchargePercent"));
    }
    assertThat(surchargePercentInDb()).isEqualTo(20);
  }

  @Test
  @DisplayName("BR-61 API công khai (chi tiết, so sánh) trả expressAvailable, expressSurchargePercent")
  void publicApis_exposeExpress() throws Exception {
    long other = createLab(fixture.createAccount(UserAccountRole.FILM_LAB_OWNER), "Lab Không Express");
    fixture.insertPackage(other, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.insertReadyMachines(other);
    jdbcTemplate.update(
        "UPDATE film_labs SET express_commitment_working_days = 1 WHERE id = ?", labId);
    int platformDefault =
        jdbcTemplate.queryForObject(
            "SELECT param_value::int FROM system_parameters"
                + " WHERE param_key = 'EXPRESS_COMMITMENT_WORKING_DAYS'",
            Integer.class);

    mockMvc
        .perform(get(PUBLIC_LABS + "/" + labId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.expressAvailable").value(true))
        .andExpect(jsonPath("$.expressSurchargePercent").value(20))
        .andExpect(jsonPath("$.expressCommitmentWorkingDays").value(1));
    mockMvc
        .perform(get(PUBLIC_LABS + "/" + other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.expressAvailable").value(false))
        .andExpect(jsonPath("$.expressSurchargePercent").value(0))
        .andExpect(jsonPath("$.expressCommitmentWorkingDays").value(platformDefault));
    mockMvc
        .perform(get(PUBLIC_LABS + "/compare").param("ids", labId + "," + other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labs[0].expressAvailable").value(true))
        .andExpect(jsonPath("$.labs[0].expressSurchargePercent").value(20))
        .andExpect(jsonPath("$.labs[0].expressCommitmentWorkingDays").value(1))
        .andExpect(jsonPath("$.labs[1].expressAvailable").value(false))
        .andExpect(jsonPath("$.labs[1].expressSurchargePercent").value(0));
  }

  // --- Báo giá (UC20) ---

  /**
   * Cuộn 1: 60.000 + scan 50.000 → 22.000; cuộn 2: 33.333, không scan → 6.666,6 → 6.667. Dòng in
   * 2 × 5.000 không chịu phụ phí.
   */
  @Test
  @DisplayName("BR-63 UC20 báo giá Express: phụ phí từng cuộn làm tròn, dòng in không chịu phụ phí")
  void quote_expressSurchargePerRoll() throws Exception {
    long oddPackageId =
        fixture.insertPackage(labId, "C-41 lẻ", "DEVELOPING", "C41", "135", 33_333, "ON_SALE");
    long printSizeId = fixture.catalogId("print_sizes", "4R");
    jdbcTemplate.update(
        "INSERT INTO print_price_tiers (film_lab_id, print_size_id, min_quantity, unit_price_vnd)"
            + " VALUES (?, ?, 1, 5000)",
        labId,
        printSizeId);
    String rolls = "[" + roll(packageId, scanId) + "," + roll(oddPackageId, null) + "]";
    String prints = ",\"printLines\":[{\"printSizeId\":" + printSizeId + ",\"quantity\":2}]";

    quote(body("STANDARD", rolls, prints))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.serviceTier").value("STANDARD"))
        .andExpect(jsonPath("$.rolls[0].expressSurchargeVnd").value(0))
        .andExpect(jsonPath("$.expressSurchargeVnd").value(0))
        .andExpect(jsonPath("$.estimatedTotalVnd").value(153_333));

    quote(body("EXPRESS", rolls, prints))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.serviceTier").value("EXPRESS"))
        .andExpect(jsonPath("$.rolls[0].rollPriceVnd").value(110_000))
        .andExpect(jsonPath("$.rolls[0].expressSurchargeVnd").value(22_000))
        .andExpect(jsonPath("$.rolls[1].expressSurchargeVnd").value(6_667))
        .andExpect(jsonPath("$.subtotalVnd").value(143_333))
        .andExpect(jsonPath("$.printSubtotalVnd").value(10_000))
        .andExpect(jsonPath("$.expressSurchargeVnd").value(28_667))
        .andExpect(jsonPath("$.estimatedTotalVnd").value(182_000));

    assertThat(allocationCount()).as("báo giá không giữ suất").isZero();
  }

  @Test
  @DisplayName("BR-61 UC20 ngày dự kiến: Express 2 ngày làm việc, sớm hơn Standard 5 ngày")
  void quote_expressReturnsEarlierThanStandard() throws Exception {
    Instant standard = expectedReturnAt(quote(body("STANDARD", rolls(1), "")));
    Instant express = expectedReturnAt(quote(body("EXPRESS", rolls(1), "")));

    assertThat(express).isBefore(standard);
    assertThat(vietnamDate(express)).isEqualTo(today.plusDays(2));
    assertThat(vietnamDate(standard)).isEqualTo(today.plusDays(5));
  }

  @Test
  @DisplayName("BR-61 UC20 lab nghỉ ngày mai: ngày dự kiến Express nhảy qua ngày nghỉ")
  void quote_expressSkipsClosedDay() throws Exception {
    jdbcTemplate.update(
        "UPDATE film_lab_opening_hours SET is_closed = true, opens_at = NULL, closes_at = NULL"
            + " WHERE film_lab_id = ? AND day_of_week = ?",
        labId,
        today.plusDays(1).getDayOfWeek().getValue());

    Instant express = expectedReturnAt(quote(body("EXPRESS", rolls(1), "")));

    assertThat(vietnamDate(express)).isEqualTo(today.plusDays(3));
  }

  // --- Tạo đơn (UC20) ---

  @Test
  @DisplayName("BR-61 BR-63 UC20 tạo đơn Express: chụp phụ phí vào film_rolls, service_tier EXPRESS")
  void create_express() throws Exception {
    long orderId =
        idOf(
            create(body("EXPRESS", rolls(2), ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estimatedTotalVnd").value(264_000)));

    assertThat(column(orderId, "service_tier")).isEqualTo("EXPRESS");
    assertThat(surcharges(orderId)).containsExactly(22_000L, 22_000L);
    assertThat(allocationCount()).as("tạo đơn không giữ suất").isZero();
  }

  @Test
  @DisplayName("BR-61 UC20 đơn Standard ở lab có Express: giá, phụ phí và ngày dự kiến không đổi")
  void create_standardUnchanged() throws Exception {
    ResultActions result =
        create(body("STANDARD", rolls(2), ""))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.estimatedTotalVnd").value(220_000));
    long orderId = idOf(result);

    assertThat(column(orderId, "service_tier")).isEqualTo("STANDARD");
    assertThat(surcharges(orderId)).containsExactly(0L, 0L);
    assertThat(vietnamDate(expectedReturnAt(result))).isEqualTo(today.plusDays(5));
  }

  @Test
  @DisplayName("BR-63 UC20 lab phụ phí 0% -> báo giá và tạo đơn Express đều 422 ORDER_EXPRESS_NOT_OFFERED")
  void express_notOffered_returns422() throws Exception {
    jdbcTemplate.update("UPDATE film_labs SET express_surcharge_percent = 0 WHERE id = ?", labId);
    String body = body("EXPRESS", rolls(1), "");

    for (ResultActions result : List.of(quote(body), create(body))) {
      result
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("ORDER_EXPRESS_NOT_OFFERED"))
          .andExpect(jsonPath("$.errors[0].field").value("serviceTier"));
    }
    assertThat(orderCount()).isZero();
  }

  @Test
  @DisplayName("UH-54 BR-61 hết suất Express trong khoảng cam kết -> 409 kèm expressAvailableFrom")
  void express_full_returns409() throws Exception {
    long busyOrderId = idOf(create(body("STANDARD", rolls(1), "")).andExpect(status().isCreated()));
    allocate(busyOrderId, today.plusDays(1), "EXPRESS", 4);
    allocate(busyOrderId, today.plusDays(2), "EXPRESS", 4);
    String express = body("EXPRESS", rolls(1), "");

    for (ResultActions result : List.of(quote(express), create(express))) {
      result
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.errorCode").value("ORDER_EXPRESS_FULL"))
          .andExpect(jsonPath("$.errors[0].field").value("serviceTier"))
          .andExpect(jsonPath("$.expressAvailableFrom").value(today.plusDays(3).toString()));
    }
    assertThat(orderCount()).isEqualTo(1);

    create(body("STANDARD", rolls(1), "")).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("UH-54 BR-61 giỏ 8 cuộn vừa 2 ngày x 4 suất; 9 cuộn -> 409")
  void express_wholeCartMustFit() throws Exception {
    quote(body("EXPRESS", rolls(8), "")).andExpect(status().isOk());
    quote(body("EXPRESS", rolls(9), ""))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.expressAvailableFrom").value(today.plusDays(3).toString()));
  }

  @Test
  @DisplayName("BR-61 UC20 không có máy chạy được theo lịch -> 409, không có expressAvailableFrom")
  void express_noSlotAtAll_returns409WithoutDate() throws Exception {
    jdbcTemplate.update(
        "UPDATE film_lab_opening_hours SET is_closed = true, opens_at = NULL, closes_at = NULL"
            + " WHERE film_lab_id = ?",
        labId);

    quote(body("EXPRESS", rolls(1), ""))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_EXPRESS_FULL"))
        .andExpect(jsonPath("$.expressAvailableFrom").doesNotExist());
  }

  // --- Xếp lịch (UC69) ---

  /**
   * Ngày mai đã đầy 12 suất Standard. Đơn Express đi từ tạo đơn → nhận đơn → nhận phim vẫn được xếp
   * vào ngày mai bằng phần Express; đơn Standard cùng lúc phải lùi sang ngày kia.
   */
  @Test
  @DisplayName("UC69 BR-61 đơn Express tạo qua API được engine xếp trước Standard, lưu hạng EXPRESS")
  void createdExpressOrder_isScheduledAheadOfStandard() throws Exception {
    long busyOrderId = idOf(create(body("STANDARD", rolls(1), "")).andExpect(status().isCreated()));
    allocate(busyOrderId, today.plusDays(1), "STANDARD", 12);
    long standardId = createReceived("STANDARD");
    long expressId = createReceived("EXPRESS");

    proposal(standardId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.allocations", hasSize(1)))
        .andExpect(jsonPath("$.allocations[0].workDate").value(today.plusDays(2).toString()));
    ResultActions express =
        proposal(expressId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.feasible").value(true))
            .andExpect(jsonPath("$.allocations", hasSize(1)))
            .andExpect(jsonPath("$.allocations[0].workDate").value(today.plusDays(1).toString()));
    Instant commitment = Instant.parse(JsonPath.read(content(express), "$.tierCommitmentAt"));
    assertThat(vietnamDate(commitment)).isEqualTo(today.plusDays(2));

    mockMvc
        .perform(
            post(LAB_ORDERS + "/" + expressId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_PROCESSING"));
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT service_tier FROM order_capacity_allocations WHERE service_order_id = ?",
                String.class,
                expressId))
        .containsExactly("EXPRESS");
    // UC23: giá chốt gồm cả phụ phí Express đã chụp.
    assertThat(column(expressId, "final_total_vnd")).isEqualTo(132_000L);
  }

  // --- helpers ---

  private long createLab(UserAccount labOwner, String name) {
    long id = fixture.createLab(labOwner, name);
    labIds.add(id);
    fixture.setAcceptingOrders(id, true);
    return id;
  }

  private void insertMachine(String type, int capacityPerHour) {
    long machineId =
        jdbcTemplate.queryForObject(
            "INSERT INTO machines (film_lab_id, machine_code, machine_type, capacity_per_hour,"
                + " status) VALUES (?, ?, ?, ?, 'ACTIVE') RETURNING id",
            Long.class,
            labId,
            "B3-" + type,
            type,
            capacityPerHour);
    if (type.equals("PROCESSOR")) {
      jdbcTemplate.update(
          "INSERT INTO machine_film_processes (machine_id, film_process_id) VALUES (?, ?)",
          machineId,
          processC41Id);
    }
    jdbcTemplate.update(
        "INSERT INTO machine_film_formats (machine_id, film_format_id) VALUES (?, ?)",
        machineId,
        format135Id);
    for (int day = 1; day <= 7; day++) {
      jdbcTemplate.update(
          "INSERT INTO machine_working_hours (machine_id, day_of_week, is_closed, opens_at,"
              + " closes_at) VALUES (?, ?, false, '08:00', '16:00')",
          machineId,
          day);
    }
  }

  private void allocate(long orderId, LocalDate workDate, String tier, int rollCount) {
    jdbcTemplate.update(
        "INSERT INTO order_capacity_allocations (service_order_id, film_lab_id, work_date,"
            + " film_process_id, film_format_id, service_tier, roll_count, order_received_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, now())",
        orderId,
        labId,
        workDate,
        processC41Id,
        format135Id,
        tier,
        rollCount);
  }

  private void toggleAppendOnly(String table, String action) {
    jdbcTemplate.execute(
        "ALTER TABLE " + table + " " + action + " TRIGGER " + table + "_append_only");
  }

  private String roll(long servicePackageId, Long scanOptionId) {
    return """
        {"filmStockNameText":"Kodak Gold 200","filmFormatId":%d,"exposureCount":36,
         "servicePackageId":%d,"servicePackageScanOptionId":%s,"pushPullStops":0}
        """
        .formatted(format135Id, servicePackageId, scanOptionId);
  }

  private String rolls(int count) {
    return "[" + String.join(",", Collections.nCopies(count, roll(packageId, scanId))) + "]";
  }

  private String body(String tier, String rolls, String extra) {
    return """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"%s",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB","rolls":%s%s}
        """
        .formatted(UUID.randomUUID(), labId, tier, rolls, extra);
  }

  private ResultActions quote(String body) throws Exception {
    return postAsPhotographer(QUOTE, body);
  }

  private ResultActions create(String body) throws Exception {
    return postAsPhotographer(ORDERS, body);
  }

  private ResultActions postAsPhotographer(String path, String body) throws Exception {
    return mockMvc.perform(
        post(path)
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions updateSettings(String extra) throws Exception {
    return mockMvc.perform(
        put(SETTINGS)
            .header(HttpHeaders.AUTHORIZATION, bearer(owner))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"qcBufferHours\":4,\"expressDailyCapPercent\":25,"
                    + "\"expressCommitmentWorkingDays\":2"
                    + extra
                    + "}"));
  }

  /** Đơn 1 cuộn: tạo → lab nhận đơn → lab nhận phim, chờ xếp máy. */
  private long createReceived(String tier) throws Exception {
    long orderId = idOf(create(body(tier, rolls(1), "")).andExpect(status().isCreated()));
    mockMvc
        .perform(
            post(LAB_ORDERS + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    long rollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM film_rolls WHERE service_order_id = ?", Long.class, orderId);
    byte[] png = new byte[256];
    byte[] header = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    System.arraycopy(header, 0, png, 0, header.length);
    byte[] data =
        ("{\"rolls\":[{\"filmRollId\":" + rollId + ",\"received\":true}]}")
            .getBytes(StandardCharsets.UTF_8);
    mockMvc
        .perform(
            multipart(LAB_ORDERS + "/" + orderId + "/receipt")
                .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data))
                .file(new MockMultipartFile("photos", "a.png", "image/png", png))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    return orderId;
  }

  private ResultActions proposal(long orderId) throws Exception {
    return mockMvc.perform(
        get(LAB_ORDERS + "/" + orderId + "/schedule-proposal")
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private static String content(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  private static long idOf(ResultActions result) throws Exception {
    return ((Number) JsonPath.read(content(result), "$.id")).longValue();
  }

  private static Instant expectedReturnAt(ResultActions result) throws Exception {
    return Instant.parse(JsonPath.read(content(result), "$.expectedReturnAt"));
  }

  private static LocalDate vietnamDate(Instant instant) {
    return instant.atZone(VIETNAM).toLocalDate();
  }

  private Object column(long orderId, String name) {
    return jdbcTemplate.queryForMap("SELECT * FROM service_orders WHERE id = ?", orderId).get(name);
  }

  private List<Long> surcharges(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT express_surcharge_vnd FROM film_rolls WHERE service_order_id = ?"
            + " ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private Integer surchargePercentInDb() {
    return jdbcTemplate.queryForObject(
        "SELECT express_surcharge_percent FROM film_labs WHERE id = ?", Integer.class, labId);
  }

  private Integer orderCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM service_orders WHERE film_lab_id = ?", Integer.class, labId);
  }

  private Integer allocationCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM order_capacity_allocations WHERE film_lab_id = ?",
        Integer.class,
        labId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
