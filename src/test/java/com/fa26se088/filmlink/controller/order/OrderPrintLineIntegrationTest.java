package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * B1-20 (UC20, UC23, BR-63): dòng in khi báo giá / tạo đơn, chốt giá khi nhận phim và hiển thị cho
 * lab, trên DB thật (schema test).
 *
 * <p>Dữ liệu: gói C-41 35 mm 60.000 + scan L 50.000 (như TC-F08-01, 2 cuộn = 220.000). Lab có giá
 * in 4R: bậc 1 → 5.000, bậc 20 → 4.000; 6R: bậc 1 → 12.000; không có giá 5R. Đơn PAY_AT_LAB, tự
 * mang phim (không cần thanh toán online để tới {@code AWAITING_FILM}).
 *
 * <p>Dọn dữ liệu: {@code film_handovers}, {@code film_handover_photos} là append-only; {@link
 * #cleanUp()} tạm tắt trigger trong cùng transaction với câu DELETE (như {@code
 * LabFilmReceiptIntegrationTest}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderPrintLineIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long scanLId;
  private long format135Id;
  private long size4rId;
  private long size5rId;
  private long size6rId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab Đặt In");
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
    size5rId = fixture.catalogId("print_sizes", "5R");
    size6rId = fixture.catalogId("print_sizes", "6R");
    insertTier(size4rId, 1, 5_000);
    insertTier(size4rId, 20, 4_000);
    insertTier(size6rId, 1, 12_000);
  }

  @AfterEach
  void cleanUp() {
    String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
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
              "ALTER TABLE film_handover_photos DISABLE TRIGGER film_handover_photos_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE film_handovers DISABLE TRIGGER film_handovers_append_only");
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
        });
    jdbcTemplate.update("DELETE FROM order_print_lines WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    jdbcTemplate.update("DELETE FROM print_price_tiers WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  /**
   * BR-63: 4R × 25 tấm từ cuộn 1 áp bậc 20 (4.000) = 100.000; 6R × 2 cho cả đơn = 24.000. Tiền cuộn
   * (TC-F08-01) giữ 220.000 trong {@code subtotalVnd}; tổng tạm tính 344.000.
   */
  @Test
  @DisplayName(
      "B1-20 báo giá: 4R x 25 tấm áp bậc 20 = 100.000, 6R x 2 cho cả đơn = 24.000, tổng cộng đúng")
  void b120_quoteAppliesQuantityTiers() throws Exception {
    mockMvc
        .perform(
            post(ORDERS_PATH + "/quote")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(null, standardPrintLines())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls", hasSize(2)))
        .andExpect(jsonPath("$.subtotalVnd").value(220_000))
        .andExpect(jsonPath("$.printLines", hasSize(2)))
        .andExpect(jsonPath("$.printLines[0].code").value("4R"))
        .andExpect(jsonPath("$.printLines[0].quantity").value(25))
        .andExpect(jsonPath("$.printLines[0].rollSequence").value(1))
        .andExpect(jsonPath("$.printLines[0].unitPriceVnd").value(4_000))
        .andExpect(jsonPath("$.printLines[0].amountVnd").value(100_000))
        .andExpect(jsonPath("$.printLines[1].code").value("6R"))
        .andExpect(jsonPath("$.printLines[1].rollSequence", nullValue()))
        .andExpect(jsonPath("$.printLines[1].unitPriceVnd").value(12_000))
        .andExpect(jsonPath("$.printLines[1].amountVnd").value(24_000))
        .andExpect(jsonPath("$.printSubtotalVnd").value(124_000))
        .andExpect(jsonPath("$.estimatedTotalVnd").value(344_000));
  }

  /**
   * BR-63: tạo đơn chụp giá in vào {@code order_print_lines} (cuộn 1 / cả đơn); lab đổi bảng giá
   * sau đó thì chi tiết đơn vẫn giữ giá cũ. Audit {@code ORDER_CREATED} có số dòng in và tiền in.
   */
  @Test
  @DisplayName("B1-20 tạo đơn lưu dòng in với giá chụp, đổi giá sau đó không ảnh hưởng đơn")
  void b120_createSnapshotsPrintPrices() throws Exception {
    long orderId = createOrder(standardPrintLines());
    List<Long> rollIds = rollIds(orderId);

    List<Map<String, Object>> lines =
        jdbcTemplate.queryForList(
            "SELECT film_roll_id, print_size_id, quantity, unit_price_vnd, amount_vnd"
                + " FROM order_print_lines WHERE service_order_id = ? ORDER BY id",
            orderId);
    assertThat(lines).hasSize(2);
    assertThat(((Number) lines.get(0).get("film_roll_id")).longValue()).isEqualTo(rollIds.get(0));
    assertThat(((Number) lines.get(0).get("print_size_id")).longValue()).isEqualTo(size4rId);
    assertThat(((Number) lines.get(0).get("unit_price_vnd")).longValue()).isEqualTo(4_000L);
    assertThat(((Number) lines.get(0).get("amount_vnd")).longValue()).isEqualTo(100_000L);
    assertThat(lines.get(1).get("film_roll_id")).isNull();
    assertThat(((Number) lines.get(1).get("amount_vnd")).longValue()).isEqualTo(24_000L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT estimated_total_vnd FROM service_orders WHERE id = ?", Long.class, orderId))
        .isEqualTo(344_000L);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT after_data ->> 'printLineCount' AS lines,"
                + " after_data ->> 'printSubtotalVnd' AS print_subtotal"
                + " FROM audit_logs WHERE action = 'ORDER_CREATED' AND target_id = ?",
            orderId);
    assertThat(audit.get("lines")).isEqualTo("2");
    assertThat(audit.get("print_subtotal")).isEqualTo("124000");

    jdbcTemplate.update("UPDATE print_price_tiers SET unit_price_vnd = 1000 WHERE film_lab_id = ?", labId);

    mockMvc
        .perform(
            get(ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estimatedTotalVnd").value(344_000))
        .andExpect(jsonPath("$.printLines", hasSize(2)))
        .andExpect(jsonPath("$.printLines[0].unitPriceVnd").value(4_000))
        .andExpect(jsonPath("$.printLines[0].amountVnd").value(100_000))
        .andExpect(jsonPath("$.printLines[0].rollSequence").value(1))
        .andExpect(jsonPath("$.printLines[0].billable").value(true))
        .andExpect(jsonPath("$.printLines[1].unitPriceVnd").value(12_000))
        .andExpect(jsonPath("$.printSubtotalVnd").value(124_000));
  }

  @Test
  @DisplayName("B1-20 khổ lab không nhận in → 422 ORDER_PRINT_SIZE_NOT_OFFERED")
  void b120_sizeNotOffered() throws Exception {
    String printLines =
        "[{\"printSizeId\":%d,\"quantity\":5,\"rollSequence\":null}]".formatted(size5rId);
    createOrderRaw(orderJson(UUID.randomUUID(), printLines))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_PRINT_SIZE_NOT_OFFERED"))
        .andExpect(jsonPath("$.errors[0].field").value("printLines[0].printSizeId"))
        .andExpect(jsonPath("$.detail", containsString("5R")));
    assertThat(orderCount()).isZero();
  }

  @Test
  @DisplayName("B1-20 rollSequence vượt số cuộn → 400")
  void b120_rollSequenceOutOfRange() throws Exception {
    String printLines =
        "[{\"printSizeId\":%d,\"quantity\":5,\"rollSequence\":3}]".formatted(size4rId);
    createOrderRaw(orderJson(UUID.randomUUID(), printLines))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[0].field").value("printLines[0].rollSequence"));
    assertThat(orderCount()).isZero();
  }

  /**
   * UC23, BR-63: lab không nhận cuộn 1 → dòng 4R của cuộn 1 không tính tiền (vẫn còn trong đơn,
   * {@code billable = false}); dòng 6R cả đơn vẫn tính vì còn cuộn 2. {@code finalTotal} = 110.000
   * (cuộn 2) + 24.000 = 134.000.
   */
  @Test
  @DisplayName("B1-20 nhận phim thiếu 1 cuộn: dòng in của cuộn đó không tính tiền, finalTotal đúng")
  void b120_receiptWithMissingRollExcludesItsPrintLine() throws Exception {
    long orderId = createOrder(standardPrintLines());
    accept(orderId);
    List<Long> rollIds = rollIds(orderId);
    String rolls =
        "[{\"filmRollId\":%d,\"received\":false},{\"filmRollId\":%d,\"received\":true}]"
            .formatted(rollIds.get(0), rollIds.get(1));

    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
                .file(
                    new MockMultipartFile(
                        "data",
                        "",
                        MediaType.APPLICATION_JSON_VALUE,
                        ("{\"rolls\":" + rolls + "}").getBytes(StandardCharsets.UTF_8)))
                .file(png("a"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(134_000))
        .andExpect(jsonPath("$.printLines", hasSize(2)))
        .andExpect(jsonPath("$.printLines[0].billable").value(false))
        .andExpect(jsonPath("$.printLines[1].billable").value(true))
        .andExpect(jsonPath("$.printSubtotalVnd").value(24_000));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT final_total_vnd FROM service_orders WHERE id = ?", Long.class, orderId))
        .isEqualTo(134_000L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM order_print_lines WHERE service_order_id = ?",
                Integer.class,
                orderId))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("B1-20 lab thấy dòng in trên chi tiết đơn")
  void b120_labSeesPrintLines() throws Exception {
    long orderId = createOrder(standardPrintLines());
    long firstRollId = rollIds(orderId).get(0);

    mockMvc
        .perform(get(LAB_ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.printLines", hasSize(2)))
        .andExpect(jsonPath("$.printLines[0].filmRollId").value(firstRollId))
        .andExpect(jsonPath("$.printLines[0].rollSequence").value(1))
        .andExpect(jsonPath("$.printLines[0].printSizeId").value(size4rId))
        .andExpect(jsonPath("$.printLines[0].code").value("4R"))
        .andExpect(jsonPath("$.printLines[0].displayName").value("4R (10x15 cm)"))
        .andExpect(jsonPath("$.printLines[0].widthMm").value(102))
        .andExpect(jsonPath("$.printLines[0].heightMm").value(152))
        .andExpect(jsonPath("$.printLines[0].quantity").value(25))
        .andExpect(jsonPath("$.printLines[0].unitPriceVnd").value(4_000))
        .andExpect(jsonPath("$.printLines[0].amountVnd").value(100_000))
        .andExpect(jsonPath("$.printLines[0].billable").value(true))
        .andExpect(jsonPath("$.printLines[1].filmRollId", nullValue()))
        .andExpect(jsonPath("$.printLines[1].code").value("6R"))
        .andExpect(jsonPath("$.printSubtotalVnd").value(124_000))
        .andExpect(jsonPath("$.estimatedTotalVnd").value(344_000));
  }

  // --- helpers ---

  private void insertTier(long printSizeId, int minQuantity, long unitPriceVnd) {
    jdbcTemplate.update(
        "INSERT INTO print_price_tiers (film_lab_id, print_size_id, min_quantity, unit_price_vnd)"
            + " VALUES (?, ?, ?, ?)",
        labId,
        printSizeId,
        minQuantity,
        unitPriceVnd);
  }

  /** 4R × 25 từ cuộn 1, 6R × 2 cho cả đơn. */
  private String standardPrintLines() {
    return """
        [{"printSizeId":%d,"quantity":25,"rollSequence":1},
         {"printSizeId":%d,"quantity":2,"rollSequence":null}]
        """
        .formatted(size4rId, size6rId);
  }

  /** Đơn PAY_AT_LAB, tự mang phim, 2 cuộn 35 mm gói mặc định + scan L. */
  private String orderJson(UUID idempotencyKey, String printLines) {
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
         "rolls":[%s],"printLines":%s}
        """
        .formatted(key, labId, String.join(",", rolls), printLines);
  }

  private ResultActions createOrderRaw(String body) throws Exception {
    return mockMvc.perform(
        post(ORDERS_PATH)
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private long createOrder(String printLines) throws Exception {
    String response =
        createOrderRaw(orderJson(UUID.randomUUID(), printLines))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private void accept(long orderId) throws Exception {
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private Integer orderCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM service_orders WHERE film_lab_id = ?", Integer.class, labId);
  }

  /** PNG tối thiểu: chỉ cần đúng magic bytes để storage nhận. */
  private static MockMultipartFile png(String name) {
    byte[] content = new byte[256];
    byte[] header = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    System.arraycopy(header, 0, content, 0, header.length);
    return new MockMultipartFile("photos", name + ".png", "image/png", content);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
