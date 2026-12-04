package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-05 + B1-06 (BR-18, UC23, UC26, UC30, UH-25, UH-40, UH-41) trên DB thật (schema test): chênh
 * lệch giá khi lab nhận phim (thêm cuộn → top-up, thiếu cuộn → hoàn), giao scan khi còn nợ →
 * {@code AWAITING_TOP_UP}, IPN top-up → {@code READY_FOR_HANDOVER}, nhận 0 cuộn → huỷ đơn + hoàn
 * 100% + cờ Admin.
 *
 * <p>Đơn ONLINE được dựng qua API: Photographer tạo đơn → payment {@code ORDER_PAYMENT} PENDING →
 * IPN thật qua {@code GET /api/v1/payments/vnpay/ipn} (profile test dùng {@code
 * MockPaymentGatewayClient}: chữ ký nào khác {@code invalid} đều hợp lệ, hoàn tiền luôn thành công).
 * Gói C-41 35 mm 80.000 + scan 30.000 = 110.000 VND / cuộn.
 *
 * <p>Cùng bộ bean override với {@code CancelBySystemIntegrationTest} để dùng lại
 * ApplicationContext.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PriceDifferenceIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final String IPN_PATH = "/api/v1/payments/vnpay/ipn";
  private static final String ARCHIVE_PATH = "/api/v1/me/archive";
  private static final List<String> NEXT_STAGES =
      List.of("DEVELOPING", "WASHING", "DRYING", "SCANNING", "QC");
  private static final AtomicInteger GATEWAY_TXN = new AtomicInteger();

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;
  @MockitoSpyBean private CapacitySchedulingService capacitySchedulingService;
  @MockitoSpyBean private ScheduleChangeService scheduleChangeService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long format135Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    format135Id = fixture.catalogId("film_formats", "135");
    labId = fixture.createLab(owner, "Lab Chênh Lệch");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(packageId, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
    when(fullResolutionLinkVerifier.verify(anyString())).thenReturn(LinkVerification.ok());
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      String rollIds = "SELECT id FROM film_rolls WHERE service_order_id IN (" + orderIds + ")";
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM scan_files WHERE film_roll_id IN (" + rollIds + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT p.blob_key FROM film_handover_photos p"
                  + " JOIN film_handovers h ON h.id = p.film_handover_id"
                  + " WHERE h.service_order_id IN ("
                  + orderIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM film_roll_damage_photos WHERE film_roll_id IN ("
                  + rollIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate.update("DELETE FROM scan_files WHERE film_roll_id IN (" + rollIds + ")");
      jdbcTemplate.update("DELETE FROM archive_rolls WHERE film_roll_id IN (" + rollIds + ")");
      jdbcTemplate.update(
          "DELETE FROM film_roll_damage_photos WHERE film_roll_id IN (" + rollIds + ")");
      transactionTemplate.executeWithoutResult(
          tx -> {
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " DISABLE TRIGGER processing_stage_records_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos DISABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers DISABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " DISABLE TRIGGER payment_gateway_events_append_only");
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
            jdbcTemplate.update(
                "DELETE FROM payment_gateway_events WHERE payment_id IN"
                    + " (SELECT id FROM payments WHERE service_order_id IN ("
                    + orderIds
                    + "))");
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " ENABLE TRIGGER payment_gateway_events_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers ENABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos ENABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " ENABLE TRIGGER processing_stage_records_append_only");
          });
      jdbcTemplate.update(
          "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Nhận phim: chênh lệch giá (B1-05) ---

  @Test
  @DisplayName("TC-F11-01 nhận đủ 2 cuộn: giá chốt 220.000, không top-up, không refund")
  void tcF1101_receiveAll_noTopUpNoRefund() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    assertThat(netPaid(orderId)).isEqualTo(220_000L);

    receipt(orderId, receiptJson(rollIds(orderId), List.of(true, true), List.of()), png("a"), png("b"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_MACHINE_ASSIGNMENT"))
        .andExpect(jsonPath("$.finalTotalVnd").value(220_000))
        .andExpect(jsonPath("$.priceLockedAt").exists())
        .andExpect(jsonPath("$.outstandingVnd").value(0));

    assertThat(paymentCount(orderId, "ORDER_TOP_UP", null)).isZero();
    assertThat(paymentCount(orderId, "ORDER_REFUND", null)).isZero();
    Map<String, Object> audit = filmReceivedAudit(orderId);
    assertThat(audit.get("top_up")).isEqualTo("0");
    assertThat(audit.get("refund")).isEqualTo("0");
    assertThat(audit.get("net_paid")).isEqualTo("220000");
  }

  @Test
  @DisplayName("TC-F11-02 nhận 3 cuộn (thêm 1): giá chốt 330.000, một ORDER_TOP_UP 110.000 PENDING")
  void tcF1102_receiveWithAddedRoll_createsTopUp() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    List<Long> rolls = rollIds(orderId);
    String orderCode = orderCode(orderId);
    clearInvocations(notificationService);

    receipt(
            orderId,
            receiptJson(rolls, List.of(true, true), List.of(rolls.get(0))),
            png("a"),
            png("b"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_MACHINE_ASSIGNMENT"))
        .andExpect(jsonPath("$.finalTotalVnd").value(330_000))
        .andExpect(jsonPath("$.outstandingVnd").value(110_000))
        .andExpect(jsonPath("$.rolls.length()").value(3))
        .andExpect(jsonPath("$.rolls[2].rollSequence").value(3))
        .andExpect(jsonPath("$.rolls[2].status").value("RECEIVED"))
        .andExpect(jsonPath("$.handovers[0].rollCount").value(3));

    List<Map<String, Object>> topUps = payments(orderId, "ORDER_TOP_UP");
    assertThat(topUps).hasSize(1);
    assertThat(((Number) topUps.get(0).get("amount_vnd")).longValue()).isEqualTo(110_000L);
    assertThat(topUps.get(0).get("status")).isEqualTo("PENDING");
    assertThat(paymentCount(orderId, "ORDER_REFUND", null)).isZero();

    Map<String, Object> added =
        jdbcTemplate.queryForMap(
            "SELECT is_added_at_receipt, status, unit_price_vnd, scan_option_price_vnd,"
                + " service_package_id, film_stock_name_text FROM film_rolls"
                + " WHERE service_order_id = ? AND roll_sequence = 3",
            orderId);
    assertThat(added.get("is_added_at_receipt")).isEqualTo(true);
    assertThat(added.get("status")).isEqualTo("RECEIVED");
    assertThat(((Number) added.get("unit_price_vnd")).longValue()).isEqualTo(80_000L);
    assertThat(((Number) added.get("scan_option_price_vnd")).longValue()).isEqualTo(30_000L);
    assertThat(((Number) added.get("service_package_id")).longValue()).isEqualTo(packageId);
    assertThat(added.get("film_stock_name_text")).isEqualTo("Kodak Gold 200");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM film_rolls WHERE service_order_id = ?"
                    + " AND is_added_at_receipt = false",
                Integer.class,
                orderId))
        .isEqualTo(2);

    getOrder(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(330_000))
        .andExpect(jsonPath("$.outstandingVnd").value(110_000));

    // MSG22
    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            contains(orderCode),
            body.capture(),
            any());
    assertThat(body.getValue())
        .isEqualTo(
            "Lab đã nhận 3 cuộn. Giá chốt là 330.000 ₫. Bạn cần thanh toán thêm 110.000 ₫.");

    Map<String, Object> audit = filmReceivedAudit(orderId);
    assertThat(audit.get("top_up")).isEqualTo("110000");
    assertThat(audit.get("refund")).isEqualTo("0");
    assertThat(audit.get("added")).isEqualTo("1");
    assertThat(audit.get("received")).isEqualTo("3");
  }

  @Test
  @DisplayName("UH-41 nhận 1/2 cuộn: hoàn 110.000, không top-up")
  void uh41_receiveFewer_refundsDifference() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    clearInvocations(notificationService);

    receipt(orderId, receiptJson(rollIds(orderId), List.of(true, false), List.of()), png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(110_000))
        .andExpect(jsonPath("$.outstandingVnd").value(0));

    List<Map<String, Object>> refunds = payments(orderId, "ORDER_REFUND");
    assertThat(refunds).hasSize(1);
    assertThat(((Number) refunds.get(0).get("amount_vnd")).longValue()).isEqualTo(110_000L);
    assertThat(refunds.get(0).get("status")).isEqualTo("SUCCEEDED");
    assertThat(paymentCount(orderId, "ORDER_TOP_UP", null)).isZero();
    assertThat(netPaid(orderId)).isEqualTo(110_000L);
    assertThat(filmReceivedAudit(orderId).get("refund")).isEqualTo("110000");

    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(notificationService)
        .notify(
            eq(photographer.getId()), eq(NotificationType.ORDER_STATUS), any(), body.capture(), any());
    assertThat(body.getValue()).contains("Bạn được hoàn 110.000 ₫");
  }

  @Test
  @DisplayName("B1-05 thêm cuộn sai sameAsRollId / quá 5 cuộn → 400, DB không đổi")
  void addedRolls_invalid_returns400() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(1);
    long otherOrderId = createPaidOnlineOrderAwaitingFilm(1);
    List<Long> rolls = rollIds(orderId);
    long foreignRoll = rollIds(otherOrderId).get(0);

    receipt(orderId, receiptJson(rolls, List.of(true), List.of(foreignRoll)), png("a"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.unknownSameAsRollIds[0]").value(foreignRoll));

    List<Long> six = List.of(rolls.get(0), rolls.get(0), rolls.get(0), rolls.get(0), rolls.get(0),
        rolls.get(0));
    receipt(orderId, receiptJson(rolls, List.of(true), six), png("a"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.field").value("addedRolls"))
        .andExpect(jsonPath("$.maxAddedRolls").value(5));

    receiptRaw(
            orderId,
            "{\"rolls\":[{\"filmRollId\":" + rolls.get(0) + ",\"received\":true}],"
                + "\"addedRolls\":[{\"filmStockNameText\":\"Portra\"}]}",
            png("a"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");
    assertThat(rollIds(orderId)).hasSize(1);
    assertThat(handoverCount(orderId)).isZero();
    assertThat(paymentCount(orderId, "ORDER_TOP_UP", null)).isZero();
  }

  @Test
  @DisplayName("B1-05 đơn PAY_AT_LAB nhận thêm cuộn: không tạo payment nào")
  void payAtLab_addedRoll_createsNoPayment() throws Exception {
    long orderId = createOrder(1, "PAY_AT_LAB");
    accept(orderId);
    List<Long> rolls = rollIds(orderId);

    receipt(
            orderId,
            "{\"rolls\":[{\"filmRollId\":"
                + rolls.get(0)
                + ",\"received\":true}],\"addedRolls\":[{\"sameAsRollId\":"
                + rolls.get(0)
                + ",\"filmStockNameText\":\"Kodak Portra 400\"}]}",
            png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(220_000))
        .andExpect(jsonPath("$.outstandingVnd").value(nullValue()))
        .andExpect(jsonPath("$.rolls[1].filmStockNameText").value("Kodak Portra 400"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payments WHERE service_order_id = ?", Integer.class, orderId))
        .isZero();
  }

  // --- Nhận 0 cuộn (B1-06) ---

  @Test
  @DisplayName("TC-F11-03 nhận 0 cuộn: CANCELLED, hoàn 100%, có audit ORDER_FLAGGED_FOR_ADMIN, filmReturnPending = false")
  void tcF1103_zeroRolls_cancelsRefundsAndFlags() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    clearInvocations(notificationService);

    receipt(
            orderId,
            "{\"rolls\":"
                + rollsOnly(rollIds(orderId), false, false)
                + ",\"note\":\"Túi phim rỗng\"}",
            png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.finalTotalVnd").value(nullValue()))
        .andExpect(jsonPath("$.filmReturnPending").value(false))
        .andExpect(jsonPath("$.outstandingVnd").value(nullValue()))
        .andExpect(jsonPath("$.handovers[0].handoverPoint").value("RECEIVED_AT_LAB"))
        .andExpect(jsonPath("$.handovers[0].rollCount").value(0))
        .andExpect(jsonPath("$.handovers[0].photos.length()").value(1));

    Map<String, Object> order =
        jdbcTemplate.queryForMap(
            "SELECT status, final_total_vnd, price_locked_at, cancellation_fee_vnd,"
                + " cancelled_by_account_id, cancellation_reason FROM service_orders WHERE id = ?",
            orderId);
    assertThat(order.get("status")).isEqualTo("CANCELLED");
    assertThat(order.get("final_total_vnd")).isNull();
    assertThat(order.get("price_locked_at")).isNull();
    assertThat(((Number) order.get("cancellation_fee_vnd")).longValue()).isZero();
    assertThat(order.get("cancelled_by_account_id")).isNull();
    assertThat((String) order.get("cancellation_reason"))
        .contains("không nhận được cuộn phim nào")
        .contains("Túi phim rỗng");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT status FROM film_rolls WHERE service_order_id = ?", String.class, orderId))
        .containsOnly("NOT_RECEIVED");

    List<Map<String, Object>> refunds = payments(orderId, "ORDER_REFUND");
    assertThat(refunds).hasSize(1);
    assertThat(((Number) refunds.get(0).get("amount_vnd")).longValue()).isEqualTo(220_000L);
    assertThat(netPaid(orderId)).isZero();

    Map<String, Object> flag =
        jdbcTemplate.queryForMap(
            "SELECT after_data ->> 'reason' AS reason,"
                + " after_data ->> 'declaredRollCount' AS declared,"
                + " after_data ->> 'photoCount' AS photos,"
                + " after_data ->> 'refundVnd' AS refund"
                + " FROM audit_logs WHERE action = 'ORDER_FLAGGED_FOR_ADMIN'"
                + " AND target_type = 'SERVICE_ORDER' AND target_id = ?",
            orderId);
    assertThat(flag.get("reason")).isEqualTo("ZERO_ROLLS_RECEIVED");
    assertThat(flag.get("declared")).isEqualTo("2");
    assertThat(flag.get("photos")).isEqualTo("1");
    assertThat(flag.get("refund")).isEqualTo("220000");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'ORDER_CANCELLED'"
                    + " AND target_id = ?",
                Integer.class,
                orderId))
        .isEqualTo(1);

    // Không có phim để trả: film-return của đơn huỷ → 409.
    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/film-return")
                .file(json("data", "{\"keepNegativesAtLab\":false}"))
                .file(png("r"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isConflict());
  }

  @Test
  @DisplayName("TC-F11-03 gửi 11 ảnh bị từ chối (kể cả khi nhận 0 cuộn), không đổi DB")
  void tcF1103_elevenPhotos_rejectedEvenWithZeroRolls() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    MockMultipartFile[] photos = new MockMultipartFile[11];
    for (int i = 0; i < photos.length; i++) {
      photos[i] = png("p" + i);
    }

    receipt(orderId, "{\"rolls\":" + rollsOnly(rollIds(orderId), false, false) + "}", photos)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.detail", containsString("đã gửi 11")));
    receipt(orderId, "{\"rolls\":" + rollsOnly(rollIds(orderId), true, true) + "}", photos)
        .andExpect(status().isBadRequest());

    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");
    assertThat(handoverCount(orderId)).isZero();
    assertThat(paymentCount(orderId, "ORDER_REFUND", null)).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM film_rolls WHERE service_order_id = ? AND status <> 'DECLARED'",
                Integer.class,
                orderId))
        .isZero();
  }

  @Test
  @DisplayName("TC-SM05-20 AWAITING_FILM nhận 0 cuộn → CANCELLED, refund 100%, cờ Admin")
  void tcSm0520_zeroRolls_photographerSeesCancelledOrder() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(1);
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");

    receipt(orderId, "{\"rolls\":" + rollsOnly(rollIds(orderId), false) + "}", png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    getOrder(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.filmReturnPending").value(false))
        .andExpect(jsonPath("$.outstandingVnd").value(nullValue()));
    assertThat(paymentCount(orderId, "ORDER_REFUND", "SUCCEEDED")).isEqualTo(1);
    assertThat(netPaid(orderId)).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'ORDER_FLAGGED_FOR_ADMIN'"
                    + " AND target_id = ?",
                Integer.class,
                orderId))
        .isEqualTo(1);
  }

  // --- Giao scan khi còn nợ, IPN top-up ---

  @Test
  @DisplayName("TC-SM05-11 giao scan khi còn nợ → AWAITING_TOP_UP, có đúng một top-up PENDING, có audit + thông báo")
  void tcSm0511_deliverWithDebt_awaitingTopUp() throws Exception {
    long orderId = createOrderAtQcWithDebt();
    long rollId = rollIds(orderId).get(0);
    long topUpId = ((Number) payments(orderId, "ORDER_TOP_UP").get(0).get("id")).longValue();
    clearInvocations(notificationService);

    deliver(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_TOP_UP"))
        .andExpect(jsonPath("$.outstandingVnd").value(110_000));

    assertThat(statusOf(orderId)).isEqualTo("AWAITING_TOP_UP");
    List<Map<String, Object>> pending =
        jdbcTemplate.queryForList(
            "SELECT id, amount_vnd FROM payments WHERE service_order_id = ?"
                + " AND purpose = 'ORDER_TOP_UP' AND status = 'PENDING'",
            orderId);
    assertThat(pending).hasSize(1);
    assertThat(((Number) pending.get(0).get("amount_vnd")).longValue()).isEqualTo(110_000L);
    // Link top-up khách đang có vẫn dùng được (không bị huỷ rồi tạo lại).
    assertThat(((Number) pending.get(0).get("id")).longValue()).isEqualTo(topUpId);

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT before_data ->> 'status' AS before_status, after_data ->> 'status' AS after_status,"
                + " after_data ->> 'outstandingVnd' AS outstanding"
                + " FROM audit_logs WHERE action = 'ORDER_SCANS_DELIVERED' AND target_id = ?",
            orderId);
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("after_status")).isEqualTo("AWAITING_TOP_UP");
    assertThat(audit.get("outstanding")).isEqualTo("110000");
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            any(),
            eq(
                "Scan của đơn "
                    + orderCode(orderId)
                    + " đã sẵn sàng. Vui lòng thanh toán thêm 110.000 ₫ để nhận kết quả."),
            any());

    // BR-18: archive hiện ảnh xem trước nhưng ẩn link file gốc khi còn nợ.
    long archiveRollId = archiveRollId(rollId);
    mockMvc
        .perform(
            get(ARCHIVE_PATH + "/rolls/" + archiveRollId)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullResolutionLink").value(nullValue()))
        .andExpect(jsonPath("$.previews.length()").value(1));
  }

  @Test
  @DisplayName("TC-SM05-14 IPN top-up thành công → READY_FOR_HANDOVER, audit ORDER_TOP_UP_PAID")
  void tcSm0514_topUpIpn_readyForHandover() throws Exception {
    long orderId = createOrderAtQcWithDebt();
    long rollId = rollIds(orderId).get(0);
    deliver(orderId).andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_TOP_UP");
    Map<String, Object> topUp = payments(orderId, "ORDER_TOP_UP").get(0);
    clearInvocations(notificationService);

    ipn((String) topUp.get("transaction_code"), 110_000L)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    assertThat(statusOf(orderId)).isEqualTo("READY_FOR_HANDOVER");
    assertThat(netPaid(orderId)).isEqualTo(220_000L);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT before_data ->> 'status' AS before_status, after_data ->> 'status' AS after_status,"
                + " after_data ->> 'paymentId' AS payment_id, after_data ->> 'amountVnd' AS amount"
                + " FROM audit_logs WHERE action = 'ORDER_TOP_UP_PAID' AND target_id = ?",
            orderId);
    assertThat(audit.get("before_status")).isEqualTo("AWAITING_TOP_UP");
    assertThat(audit.get("after_status")).isEqualTo("READY_FOR_HANDOVER");
    assertThat(audit.get("payment_id")).isEqualTo(String.valueOf(topUp.get("id")));
    assertThat(audit.get("amount")).isEqualTo("110000");
    String orderCode = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            any(),
            eq("Đã nhận thanh toán bổ sung. Kết quả đơn " + orderCode + " sẵn sàng bàn giao."),
            any());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            any(),
            eq("Khách đã thanh toán bổ sung đơn " + orderCode + ", có thể bàn giao."),
            any());

    getOrder(orderId).andExpect(jsonPath("$.outstandingVnd").value(0));
    mockMvc
        .perform(
            get(ARCHIVE_PATH + "/rolls/" + archiveRollId(rollId))
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullResolutionLink").value("https://drive.example.com/roll-1"));
  }

  @Test
  @DisplayName("B1-05 trả top-up sớm khi IN_PROCESSING: không đổi trạng thái, giao scan → READY_FOR_HANDOVER")
  void earlyTopUp_statusUnchanged_thenDeliverReady() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(1);
    List<Long> rolls = rollIds(orderId);
    receipt(orderId, receiptJson(rolls, List.of(true), List.of(rolls.get(0))), png("a"))
        .andExpect(status().isOk());
    confirmSchedule(orderId);
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    Map<String, Object> topUp = payments(orderId, "ORDER_TOP_UP").get(0);
    clearInvocations(notificationService);

    ipn((String) topUp.get("transaction_code"), 110_000L)
        .andExpect(jsonPath("$.RspCode").value("00"));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT before_data ->> 'status' AS before_status, after_data ->> 'status' AS after_status"
                + " FROM audit_logs WHERE action = 'ORDER_TOP_UP_PAID' AND target_id = ?",
            orderId);
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("after_status")).isEqualTo("IN_PROCESSING");
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            any(),
            eq("Khách đã thanh toán bổ sung đơn " + orderCode(orderId) + "."),
            any());

    recordStagesToQc(orderId);
    prepareScans(orderId);
    deliver(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("READY_FOR_HANDOVER"))
        .andExpect(jsonPath("$.outstandingVnd").value(0));
    assertThat(paymentCount(orderId, "ORDER_TOP_UP", null)).isEqualTo(1);
  }

  @Test
  @DisplayName("B1-05 cuộn hỏng khi còn nợ: top-up PENDING cũ bị huỷ, có top-up mới đúng số còn nợ")
  void rollDamagedWhileOwing_recreatesTopUp() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(2);
    List<Long> rolls = rollIds(orderId);
    receipt(
            orderId,
            receiptJson(rolls, List.of(true, true), List.of(rolls.get(0), rolls.get(1))),
            png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(440_000))
        .andExpect(jsonPath("$.outstandingVnd").value(220_000));
    confirmSchedule(orderId);

    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rolls.get(0) + "/damage")
                .file(json("data", "{\"damageNote\":\"Phim bị xước khi tráng\"}"))
                .file(png("d"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalTotalVnd").value(330_000))
        .andExpect(jsonPath("$.outstandingVnd").value(110_000));

    List<Map<String, Object>> topUps = payments(orderId, "ORDER_TOP_UP");
    assertThat(topUps).hasSize(2);
    assertThat(topUps.get(0).get("status")).isEqualTo("CANCELLED");
    assertThat(((Number) topUps.get(0).get("amount_vnd")).longValue()).isEqualTo(220_000L);
    assertThat(topUps.get(1).get("status")).isEqualTo("PENDING");
    assertThat(((Number) topUps.get(1).get("amount_vnd")).longValue()).isEqualTo(110_000L);
    assertThat(paymentCount(orderId, "ORDER_REFUND", null)).isZero();
  }

  // --- helpers: dựng đơn ---

  /**
   * Đơn ONLINE 1 cuộn đã trả 110.000; lab nhận 1 + thêm 1 cuộn (top-up 110.000 PENDING), xác nhận
   * lịch, ghi đủ công đoạn tới QC, cuộn đầu có 1 ảnh xem trước + link; cuộn thêm cũng đủ.
   */
  private long createOrderAtQcWithDebt() throws Exception {
    long orderId = createPaidOnlineOrderAwaitingFilm(1);
    List<Long> rolls = rollIds(orderId);
    receipt(orderId, receiptJson(rolls, List.of(true), List.of(rolls.get(0))), png("a"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.outstandingVnd").value(110_000));
    confirmSchedule(orderId);
    recordStagesToQc(orderId);
    prepareScans(orderId);
    return orderId;
  }

  /** Mỗi cuộn RECEIVED: 1 ảnh xem trước + link file gốc {@code .../roll-<sequence>}. */
  private void prepareScans(long orderId) throws Exception {
    List<Map<String, Object>> received =
        jdbcTemplate.queryForList(
            "SELECT id, roll_sequence FROM film_rolls WHERE service_order_id = ?"
                + " AND status = 'RECEIVED' ORDER BY roll_sequence",
            orderId);
    for (Map<String, Object> roll : received) {
      long rollId = ((Number) roll.get("id")).longValue();
      mockMvc
          .perform(
              multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/scans")
                  .file(new MockMultipartFile("files", "f.jpg", "image/jpeg", jpeg()))
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
          .andExpect(status().isOk());
      mockMvc
          .perform(
              put(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/full-resolution-link")
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"url\":\"https://drive.example.com/roll-"
                          + roll.get("roll_sequence")
                          + "\"}"))
          .andExpect(status().isOk());
    }
  }

  private void recordStagesToQc(long orderId) throws Exception {
    for (String stage : NEXT_STAGES) {
      mockMvc
          .perform(
              post(LAB_ORDERS_PATH + "/" + orderId + "/stages")
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"stage\":\"" + stage + "\"}"))
          .andExpect(status().isOk());
    }
  }

  private void confirmSchedule(long orderId) throws Exception {
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  /** Đơn ONLINE, SELF_DROP_OFF; khoản đầu trả qua IPN thật, lab đã nhận đơn ({@code AWAITING_FILM}). */
  private long createPaidOnlineOrderAwaitingFilm(int rollCount) throws Exception {
    long orderId = createOrder(rollCount, "ONLINE");
    Map<String, Object> payment = payments(orderId, "ORDER_PAYMENT").get(0);
    ipn((String) payment.get("transaction_code"), ((Number) payment.get("amount_vnd")).longValue())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_LAB_CONFIRMATION");
    accept(orderId);
    return orderId;
  }

  private long createOrder(int rollCount, String paymentMethod) throws Exception {
    long scanOption =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            packageId);
    List<String> rolls = new ArrayList<>();
    for (int i = 0; i < rollCount; i++) {
      rolls.add(
          """
          {"filmStockNameText":"Kodak Gold 200","filmFormatId":%d,"exposureCount":36,
           "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}
          """
              .formatted(format135Id, packageId, scanOption));
    }
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"%s","rolls":[%s]}
        """
            .formatted(UUID.randomUUID(), labId, paymentMethod, String.join(",", rolls));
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

  private void accept(long orderId) throws Exception {
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  // --- helpers: API ---

  /** IPN VNPay thành công; profile test dùng gateway mock nên chữ ký bất kỳ (≠ invalid) hợp lệ. */
  private ResultActions ipn(String txnRef, long amountVnd) throws Exception {
    return mockMvc.perform(
        get(IPN_PATH)
            .param("vnp_TxnRef", txnRef)
            .param("vnp_Amount", String.valueOf(amountVnd * 100L))
            .param("vnp_ResponseCode", "00")
            .param("vnp_TransactionStatus", "00")
            .param("vnp_TransactionNo", "B105" + GATEWAY_TXN.incrementAndGet())
            .param("vnp_BankCode", "NCB")
            .param("vnp_SecureHash", "test-signature"));
  }

  private ResultActions receipt(long orderId, String dataJson, MockMultipartFile... photos)
      throws Exception {
    return receiptRaw(orderId, dataJson, photos);
  }

  private ResultActions receiptRaw(long orderId, String dataJson, MockMultipartFile... photos)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt").file(json("data", dataJson));
    for (MockMultipartFile photo : photos) {
      request.file(photo);
    }
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private ResultActions deliver(long orderId) throws Exception {
    return mockMvc.perform(
        post(LAB_ORDERS_PATH + "/" + orderId + "/scan-delivery")
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private ResultActions getOrder(long orderId) throws Exception {
    return mockMvc.perform(
        get(ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)));
  }

  /** {@code {"rolls":[...],"addedRolls":[{"sameAsRollId":..}, ...]}}. */
  private static String receiptJson(
      List<Long> rollIds, List<Boolean> received, List<Long> sameAsRollIds) {
    List<String> items = new ArrayList<>();
    for (int i = 0; i < rollIds.size(); i++) {
      items.add("{\"filmRollId\":" + rollIds.get(i) + ",\"received\":" + received.get(i) + "}");
    }
    List<String> added =
        sameAsRollIds.stream().map(id -> "{\"sameAsRollId\":" + id + "}").toList();
    return "{\"rolls\":["
        + String.join(",", items)
        + "],\"addedRolls\":["
        + String.join(",", added)
        + "]}";
  }

  private static String rollsOnly(List<Long> rollIds, boolean... received) {
    List<String> items = new ArrayList<>();
    for (int i = 0; i < rollIds.size(); i++) {
      items.add("{\"filmRollId\":" + rollIds.get(i) + ",\"received\":" + received[i] + "}");
    }
    return "[" + String.join(",", items) + "]";
  }

  // --- helpers: dữ liệu ---

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private List<Map<String, Object>> payments(long orderId, String purpose) {
    return jdbcTemplate.queryForList(
        "SELECT id, transaction_code, amount_vnd, status FROM payments"
            + " WHERE service_order_id = ? AND purpose = ? ORDER BY id",
        orderId,
        purpose);
  }

  private int paymentCount(long orderId, String purpose, String status) {
    return status == null
        ? jdbcTemplate.queryForObject(
            "SELECT count(*) FROM payments WHERE service_order_id = ? AND purpose = ?",
            Integer.class,
            orderId,
            purpose)
        : jdbcTemplate.queryForObject(
            "SELECT count(*) FROM payments WHERE service_order_id = ? AND purpose = ?"
                + " AND status = ?",
            Integer.class,
            orderId,
            purpose,
            status);
  }

  private long netPaid(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(sum(CASE WHEN direction = 'IN' THEN amount_vnd ELSE -amount_vnd END), 0)"
            + " FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
        Long.class,
        orderId);
  }

  private Map<String, Object> filmReceivedAudit(long orderId) {
    return jdbcTemplate.queryForMap(
        "SELECT after_data ->> 'topUpVnd' AS top_up, after_data ->> 'refundVnd' AS refund,"
            + " after_data ->> 'netPaidVnd' AS net_paid,"
            + " after_data ->> 'addedRollCount' AS added,"
            + " after_data ->> 'receivedRollCount' AS received"
            + " FROM audit_logs WHERE action = 'ORDER_FILM_RECEIVED' AND target_id = ?",
        orderId);
  }

  private long archiveRollId(long filmRollId) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, filmRollId);
  }

  private String statusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private Integer handoverCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM film_handovers WHERE service_order_id = ?", Integer.class, orderId);
  }

  private static MockMultipartFile json(String name, String content) {
    return new MockMultipartFile(
        name, "", MediaType.APPLICATION_JSON_VALUE, content.getBytes(StandardCharsets.UTF_8));
  }

  /** PNG tối thiểu: chỉ cần đúng magic bytes để storage nhận. */
  private static MockMultipartFile png(String name) {
    byte[] content = new byte[256];
    byte[] header = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    System.arraycopy(header, 0, content, 0, header.length);
    return new MockMultipartFile("photos", name + ".png", "image/png", content);
  }

  /** JPEG thật nhỏ (ảnh xem trước phải giải mã được để đóng watermark). */
  private static byte[] jpeg() throws IOException {
    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, 0x336699);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
