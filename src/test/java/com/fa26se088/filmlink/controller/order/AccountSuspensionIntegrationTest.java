package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.account.event.AccountLockedEvent;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-17 (BR-36, UC11) trên DB thật (schema test): khoá / mở khoá tài khoản → đơn {@code
 * SUSPENDED} và trả về {@code status_before_suspension}.
 *
 * <p>Chưa có bên phát {@link AccountLockedEvent} / {@link AccountUnlockedEvent} (P-20): test phát
 * event trực tiếp bằng {@link ApplicationEventPublisher} trong một transaction (như Admin khoá tài
 * khoản trong service account) và đổi {@code user_accounts.status} bằng SQL trong cùng transaction.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountSuspensionIntegrationTest {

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

  // Cùng bộ bean override với CancelBySystemIntegrationTest để dùng lại ApplicationContext.
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;
  @MockitoSpyBean private CapacitySchedulingService capacitySchedulingService;
  @MockitoSpyBean private ScheduleChangeService scheduleChangeService;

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
    labId = fixture.createLab(owner, "Lab Tạm Ngưng");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    package135Id =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(package135Id, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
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
      jdbcTemplate.update(
          "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM shipments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Khoá ---

  @Test
  @DisplayName(
      "TC-SM05-17 khoá tài khoản Photographer: đơn IN_PROCESSING → SUSPENDED, lưu"
          + " status_before_suspension, có audit + thông báo cho lab")
  void tcSm0517_lockPhotographer_suspendsInProcessingOrder() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long netPaidBefore = netPaid(orderId);
    clearInvocations(notificationService);

    lock(photographer, 999L);

    Map<String, Object> order = orderRow(orderId);
    assertThat(order.get("status")).isEqualTo("SUSPENDED");
    assertThat(order.get("status_before_suspension")).isEqualTo("IN_PROCESSING");
    assertThat(order.get("cancelled_at")).isNull();
    // BR-36: không huỷ, không hoàn tiền.
    assertThat(netPaid(orderId)).isEqualTo(netPaidBefore);
    assertThat(refundCount(orderId)).isZero();

    Map<String, Object> audit = audit("ORDER_SUSPENDED", orderId);
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("after_status")).isEqualTo("SUSPENDED");
    assertThat(audit.get("status_before_suspension")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("account_id")).isEqualTo(String.valueOf(photographer.getId()));
    assertThat(audit.get("actor_account_id")).isEqualTo("999");

    String code = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " tạm ngưng"),
            eq("Đơn " + code + " tạm ngưng do tài khoản liên quan bị khoá. Admin sẽ xử lý."),
            any());
    verify(notificationService, never())
        .notify(eq(photographer.getId()), any(), any(), any(), any());
  }

  @Test
  @DisplayName("B1-17 khoá hai lần: idempotent, không đổi status_before_suspension")
  void b117_lockTwice_isIdempotent() throws Exception {
    long orderId = createOrderWithStatus("IN_PROCESSING");

    lock(photographer, null);
    lock(photographer, null);

    Map<String, Object> order = orderRow(orderId);
    assertThat(order.get("status")).isEqualTo("SUSPENDED");
    assertThat(order.get("status_before_suspension")).isEqualTo("IN_PROCESSING");
    assertThat(auditCount("ORDER_SUSPENDED", orderId)).isEqualTo(1);
  }

  @Test
  @DisplayName("B1-17 đơn CLOSED / CANCELLED không bị đụng")
  void b117_closedAndCancelledOrders_untouched() throws Exception {
    long closed = createOrderWithStatus("CLOSED");
    long cancelled = createOrderWithStatus("CANCELLED");
    clearInvocations(notificationService);

    lock(photographer, null);

    assertThat(orderRow(closed).get("status")).isEqualTo("CLOSED");
    assertThat(orderRow(cancelled).get("status")).isEqualTo("CANCELLED");
    assertThat(orderRow(closed).get("status_before_suspension")).isNull();
    assertThat(auditCount("ORDER_SUSPENDED", closed)).isZero();
    assertThat(auditCount("ORDER_SUSPENDED", cancelled)).isZero();
    verify(notificationService, never()).notify(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("B1-17 khoá chủ lab: các đơn mở của lab bị SUSPENDED")
  void b117_lockLabOwner_suspendsOpenOrdersOfLab() throws Exception {
    long awaitingFilm = createOrderWithStatus("AWAITING_FILM");
    long delivered = createOrderWithStatus("DELIVERED");
    long closed = createOrderWithStatus("CLOSED");
    clearInvocations(notificationService);

    lock(owner, null);

    assertThat(orderRow(awaitingFilm).get("status")).isEqualTo("SUSPENDED");
    assertThat(orderRow(awaitingFilm).get("status_before_suspension")).isEqualTo("AWAITING_FILM");
    assertThat(orderRow(delivered).get("status")).isEqualTo("SUSPENDED");
    assertThat(orderRow(delivered).get("status_before_suspension")).isEqualTo("DELIVERED");
    assertThat(orderRow(closed).get("status")).isEqualTo("CLOSED");
    assertThat(auditCount("ORDER_SUSPENDED", awaitingFilm)).isEqualTo(1);
    // Khoá chủ lab → báo Photographer.
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + orderCode(awaitingFilm) + " tạm ngưng"),
            contains("tài khoản liên quan bị khoá"),
            any());
    verify(notificationService, never()).notify(eq(owner.getId()), any(), any(), any(), any());
  }

  @Test
  @DisplayName("B1-17 đơn SUSPENDED: Photographer huỷ → 409")
  void b117_photographerCancelsSuspendedOrder_returns409() throws Exception {
    long orderId = createOrderWithStatus("AWAITING_FILM");
    lock(owner, null);
    assertThat(orderRow(orderId).get("status")).isEqualTo("SUSPENDED");

    mockMvc
        .perform(
            post(ORDERS_PATH + "/" + orderId + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Không muốn chờ nữa\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));

    assertThat(orderRow(orderId).get("status")).isEqualTo("SUSPENDED");
  }

  // --- Mở khoá ---

  @Test
  @DisplayName(
      "TC-SM05-18 mở khoá: đơn SUSPENDED → IN_PROCESSING, status_before_suspension = null, có"
          + " audit + thông báo")
  void tcSm0518_unlock_resumesSuspendedOrder() throws Exception {
    long orderId = createPaidOrderInProcessing();
    lock(photographer, 999L);
    assertThat(orderRow(orderId).get("status")).isEqualTo("SUSPENDED");
    clearInvocations(notificationService);

    unlock(photographer, 999L);

    Map<String, Object> order = orderRow(orderId);
    assertThat(order.get("status")).isEqualTo("IN_PROCESSING");
    assertThat(order.get("status_before_suspension")).isNull();

    Map<String, Object> audit = audit("ORDER_RESUMED", orderId);
    assertThat(audit.get("before_status")).isEqualTo("SUSPENDED");
    assertThat(audit.get("after_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("account_id")).isEqualTo(String.valueOf(photographer.getId()));
    assertThat(audit.get("actor_account_id")).isEqualTo("999");

    String title = "Đơn " + orderCode(orderId) + " tiếp tục xử lý";
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq(title),
            contains("IN_PROCESSING"),
            any());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq(title),
            contains("IN_PROCESSING"),
            any());
  }

  @Test
  @DisplayName("B1-17 mở khoá một bên khi bên còn lại vẫn bị khoá: đơn giữ SUSPENDED")
  void b117_unlockWhileOtherPartyLocked_staysSuspended() throws Exception {
    long orderId = createOrderWithStatus("IN_PROCESSING");
    lock(photographer, null);
    lock(owner, null);
    clearInvocations(notificationService);

    unlock(photographer, null);

    Map<String, Object> order = orderRow(orderId);
    assertThat(order.get("status")).isEqualTo("SUSPENDED");
    assertThat(order.get("status_before_suspension")).isEqualTo("IN_PROCESSING");
    assertThat(auditCount("ORDER_RESUMED", orderId)).isZero();
    verify(notificationService, never()).notify(any(), any(), any(), any(), any());

    unlock(owner, null);

    assertThat(orderRow(orderId).get("status")).isEqualTo("IN_PROCESSING");
    assertThat(auditCount("ORDER_RESUMED", orderId)).isEqualTo(1);
  }

  @Test
  @DisplayName("C1-IT-01 mở khoá tài khoản không khôi phục đơn SUSPENDED đang có vận đơn LOST")
  void c1It01_unlockWhileShipmentLost_staysSuspended() throws Exception {
    long orderId = createOrderWithStatus("AWAITING_FILM");
    lock(photographer, 999L);
    jdbcTemplate.update(
        """
        INSERT INTO shipments (
            service_order_id, direction, shipping_type, provider, integration_mode,
            status, recipient_address_line, recipient_district, recipient_province, recipient_phone
        ) VALUES (?, 'TO_LAB', 'PICKUP', 'MOCK', 'API', 'LOST',
                  '123 Nguyen Hue', 'Quan 1', 'Ho Chi Minh', '0901234567')
        """,
        orderId);
    clearInvocations(notificationService);

    unlock(photographer, 999L);

    Map<String, Object> order = orderRow(orderId);
    assertThat(order.get("status")).isEqualTo("SUSPENDED");
    assertThat(order.get("status_before_suspension")).isEqualTo("AWAITING_FILM");
    assertThat(auditCount("ORDER_RESUMED", orderId)).isZero();
    verify(notificationService, never()).notify(any(), any(), any(), any(), any());
  }

  // --- helpers ---

  /** Như Admin khoá tài khoản (P-20): đổi status và phát event trong cùng transaction. */
  private void lock(UserAccount account, Long actorId) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          jdbcTemplate.update(
              "UPDATE user_accounts SET status = 'LOCKED', lock_reason = ? WHERE id = ?",
              "Vi phạm điều khoản sử dụng (test B1-17)",
              account.getId());
          eventPublisher.publishEvent(new AccountLockedEvent(account.getId(), actorId));
        });
  }

  private void unlock(UserAccount account, Long actorId) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          jdbcTemplate.update(
              "UPDATE user_accounts SET status = 'ACTIVE', lock_reason = NULL WHERE id = ?",
              account.getId());
          eventPublisher.publishEvent(new AccountUnlockedEvent(account.getId(), actorId));
        });
  }

  /** Đơn PAY_AT_LAB tạo qua API rồi đặt trạng thái bằng SQL (đủ cho kiểm tạm ngưng). */
  private long createOrderWithStatus(String orderStatus) throws Exception {
    long orderId = createOrder("PAY_AT_LAB");
    String extra =
        switch (orderStatus) {
          case "CLOSED" -> ", closed_at = now()";
          case "CANCELLED" ->
              ", cancelled_at = now(), cancellation_reason = 'Test B1-17',"
                  + " cancellation_fee_vnd = 0";
          default -> "";
        };
    jdbcTemplate.update(
        "UPDATE service_orders SET status = ?" + extra + " WHERE id = ?", orderStatus, orderId);
    assertThat(orderRow(orderId).get("status")).isEqualTo(orderStatus);
    return orderId;
  }

  /** Đơn ONLINE 1 cuộn đã thanh toán (giả lập IPN), lab nhận đơn, nhận phim, xác nhận ngày hẹn. */
  private long createPaidOrderInProcessing() throws Exception {
    long orderId = createOrder("ONLINE");
    markOrderPaid(orderId);
    assertThat(orderRow(orderId).get("status")).isEqualTo("AWAITING_LAB_CONFIRMATION");
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId).andExpect(status().isOk());
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    assertThat(orderRow(orderId).get("status")).isEqualTo("IN_PROCESSING");
    return orderId;
  }

  /** Như IPN thành công: payment PENDING → SUCCEEDED và phát event trong cùng transaction. */
  private void markOrderPaid(long orderId) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          Map<String, Object> payment =
              jdbcTemplate.queryForMap(
                  "SELECT id, amount_vnd FROM payments WHERE service_order_id = ?"
                      + " AND purpose = 'ORDER_PAYMENT' AND status = 'PENDING'"
                      + " ORDER BY id DESC LIMIT 1",
                  orderId);
          long paymentId = ((Number) payment.get("id")).longValue();
          long amount = ((Number) payment.get("amount_vnd")).longValue();
          jdbcTemplate.update(
              "UPDATE payments SET status = 'SUCCEEDED', succeeded_at = now(),"
                  + " gateway_transaction_no = 'B117TEST' WHERE id = ?",
              paymentId);
          eventPublisher.publishEvent(
              new PaymentSucceededEvent(
                  paymentId, PaymentPurpose.ORDER_PAYMENT, orderId, null, amount, Instant.now()));
        });
  }

  /** Đơn SELF_DROP_OFF, Standard, 1 cuộn 135 C-41 Kodak Gold 200, scan M. */
  private long createOrder(String paymentMethod) throws Exception {
    long scanOptionId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            package135Id);
    long goldId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM film_stocks WHERE manufacturer = 'Kodak' AND stock_name = 'Gold 200'",
            Long.class);
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"%s","rolls":[
         {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,
          "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}]}
        """
            .formatted(
                UUID.randomUUID(),
                labId,
                paymentMethod,
                goldId,
                format135Id,
                package135Id,
                scanOptionId);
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

  /** Lab nhận đủ mọi cuộn, 1 ảnh bằng chứng (BR-25). */
  private ResultActions receiveAll(long orderId) throws Exception {
    String items =
        String.join(
            ",",
            jdbcTemplate
                .queryForList(
                    "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
                    Long.class,
                    orderId)
                .stream()
                .map(id -> "{\"filmRollId\":" + id + ",\"received\":true}")
                .toList());
    return mockMvc.perform(
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
            .file(
                new MockMultipartFile(
                    "data",
                    "",
                    MediaType.APPLICATION_JSON_VALUE,
                    ("{\"rolls\":[" + items + "]}").getBytes(StandardCharsets.UTF_8)))
            .file(new MockMultipartFile("photos", "r0.jpg", "image/jpeg", jpeg()))
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private Map<String, Object> orderRow(long orderId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, status_before_suspension, cancelled_at FROM service_orders WHERE id = ?",
        orderId);
  }

  private Map<String, Object> audit(String action, long orderId) {
    return jdbcTemplate.queryForMap(
        "SELECT before_data ->> 'status' AS before_status,"
            + " after_data ->> 'status' AS after_status,"
            + " after_data ->> 'statusBeforeSuspension' AS status_before_suspension,"
            + " after_data ->> 'accountId' AS account_id,"
            + " after_data ->> 'actorAccountId' AS actor_account_id"
            + " FROM audit_logs WHERE action = ? AND target_type = 'SERVICE_ORDER'"
            + " AND target_id = ?",
        action,
        orderId);
  }

  private int auditCount(String action, long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = ? AND target_type = 'SERVICE_ORDER'"
            + " AND target_id = ?",
        Integer.class,
        action,
        orderId);
  }

  private long netPaid(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(sum(CASE WHEN direction = 'IN' THEN amount_vnd ELSE -amount_vnd END), 0)"
            + " FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
        Long.class,
        orderId);
  }

  private int refundCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_REFUND'",
        Integer.class,
        orderId);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }

  /** JPEG 8×8 sinh bằng {@link BufferedImage}. */
  private static byte[] jpeg() throws IOException {
    BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 8; x++) {
      image.setRGB(x, 0, 0x336699);
    }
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
