package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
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
 * B1-16 / B1-18 / B1-19 / UH-18 trên DB thật (schema test): 4 job tự động của Service Order, gọi
 * thẳng method service (không chờ cron; {@code filmlink.scheduling.enabled=false} trong test).
 *
 * <p>"Quá hạn" được dựng bằng cách lùi mốc thời gian của đơn bằng SQL ({@code created_at}, {@code
 * lab_response_due_at}, {@code accepted_at}, {@code delivered_at}) thay cho đồng hồ giả: tương
 * đương đồng hồ tiến lên, không cần đổi bean {@code Clock} (giữ chung ApplicationContext). Tham số
 * hệ thống dùng giá trị seed: 24 giờ chưa trả, 7 ngày không mang phim, 7 ngày tự đóng.
 *
 * <p>Job quét mọi đơn quá hạn của schema test, nên test chỉ kiểm đơn của mình, không kiểm số đếm
 * chính xác.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ServiceOrderAutomationJobIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ServiceOrderService serviceOrderService;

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
    labId = fixture.createLab(owner, "Lab Job Tự Động");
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
      jdbcTemplate.update("DELETE FROM commissions WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- UH-18: đơn ONLINE chưa thanh toán ---

  @Test
  @DisplayName("TC-SM05-04 đơn ONLINE chưa trả quá 24 giờ → job huỷ, có audit + thông báo")
  void tcSm0504_unpaidOnlineOverdue_cancelled() throws Exception {
    long overdue = createOrder("ONLINE");
    long notYet = createOrder("ONLINE");
    long payAtLab = createOrder("PAY_AT_LAB");
    shift(overdue, "created_at", "25 hours");
    shift(notYet, "created_at", "23 hours");
    // PAY_AT_LAB không qua bước thanh toán; ép về AWAITING_PAYMENT để chắc job lọc theo phương thức.
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'AWAITING_PAYMENT',"
            + " created_at = now() - interval '25 hours' WHERE id = ?",
        payAtLab);
    clearInvocations(notificationService);

    int processed = serviceOrderService.cancelUnpaidOverdueOrders();

    assertThat(processed).isPositive();
    assertThat(statusOf(overdue)).isEqualTo("CANCELLED");
    assertThat(cancellationReason(overdue))
        .startsWith(SystemCancellationReason.PAYMENT_EXPIRED.label() + " — Quá 24 giờ");
    assertThat(pendingOrderPayments(overdue)).isZero();
    assertSystemAudit(overdue, "ORDER_CANCELLED", "System: PAYMENT_EXPIRED");
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + orderCode(overdue) + " đã bị huỷ"),
            contains(SystemCancellationReason.PAYMENT_EXPIRED.label()),
            any());

    assertThat(statusOf(notYet)).isEqualTo("AWAITING_PAYMENT");
    assertThat(statusOf(payAtLab)).isEqualTo("AWAITING_PAYMENT");
  }

  // --- B1-18: lab không phản hồi ---

  @Test
  @DisplayName("TC-SM05-06 lab không phản hồi đúng hạn → job huỷ, hoàn 100%")
  void tcSm0506_labNoResponse_cancelledAndRefunded() throws Exception {
    long orderId = createPaidOrderAwaitingLab();
    long netPaid = netPaid(orderId);
    assertThat(netPaid).isPositive();
    shift(orderId, "lab_response_due_at", "1 minute");

    serviceOrderService.cancelLabNoResponseOrders();

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(cancellationReason(orderId))
        .startsWith(SystemCancellationReason.LAB_NO_RESPONSE.label() + " — Hạn phản hồi ");
    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    assertThat(netPaid(orderId)).isZero();
  }

  @Test
  @DisplayName(
      "TC-F09-03 chạy job lab-response hai lần (clock + 25 h): CANCELLED một lần, đúng một refund,"
          + " audit actor System")
  void tcF0903_labResponseJobTwice_idempotent() throws Exception {
    long orderId = createPaidOrderAwaitingLab();
    long netPaid = netPaid(orderId);
    shift(orderId, "lab_response_due_at", "1 minute");

    serviceOrderService.cancelLabNoResponseOrders();
    // Lần chạy sau, 25 giờ sau: lùi thêm mọi mốc của đơn 25 giờ (tương đương clock + 25 h).
    jdbcTemplate.update(
        "UPDATE service_orders SET lab_response_due_at = lab_response_due_at - interval '25 hours',"
            + " created_at = created_at - interval '25 hours',"
            + " cancelled_at = cancelled_at - interval '25 hours' WHERE id = ?",
        orderId);
    serviceOrderService.cancelLabNoResponseOrders();

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    assertThat(auditCount(orderId, "ORDER_CANCELLED")).isEqualTo(1);
    assertSystemAudit(orderId, "ORDER_CANCELLED", "System: LAB_NO_RESPONSE");
  }

  @Test
  @DisplayName("B1-18 Job: một đơn lỗi không chặn các đơn còn lại")
  void labResponseJob_oneOrderFails_othersStillCancelled() throws Exception {
    long failing = createPaidOrderAwaitingLab();
    long healthy = createPaidOrderAwaitingLab();
    shift(failing, "lab_response_due_at", "2 minutes");
    shift(healthy, "lab_response_due_at", "1 minute");
    doThrow(new IllegalStateException("simulated release failure"))
        .when(capacitySchedulingService)
        .release(failing);

    serviceOrderService.cancelLabNoResponseOrders();

    // Đơn lỗi rollback trọn vẹn (không huỷ, không refund); đơn kia vẫn được huỷ.
    assertThat(statusOf(failing)).isEqualTo("AWAITING_LAB_CONFIRMATION");
    assertThat(refundAmounts(failing)).isEmpty();
    assertThat(auditCount(failing, "ORDER_CANCELLED")).isZero();
    assertThat(statusOf(healthy)).isEqualTo("CANCELLED");
    assertThat(refundAmounts(healthy)).hasSize(1);
  }

  @Test
  @DisplayName("B1-18 đơn lab đã nhận trước khi job chạy thì không bị đụng")
  void labResponseJob_acceptedOrder_untouched() throws Exception {
    long orderId = createPaidOrderAwaitingLab();
    accept(orderId);
    shift(orderId, "lab_response_due_at", "1 minute");

    serviceOrderService.cancelLabNoResponseOrders();

    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");
    assertThat(refundAmounts(orderId)).isEmpty();
  }

  // --- B1-19: khách không mang phim tới ---

  @Test
  @DisplayName("TC-SM05-08 SELF_DROP_OFF quá hạn mang phim → job huỷ; PICKUP không bị đụng")
  void tcSm0508_selfDropOffOverdue_cancelled_pickupUntouched() throws Exception {
    long selfDropOff = createOrder("PAY_AT_LAB");
    long pickup = createOrder("PAY_AT_LAB");
    accept(selfDropOff);
    accept(pickup);
    jdbcTemplate.update(
        "UPDATE service_orders SET film_handover_method = 'PICKUP',"
            + " customer_address_line = '12 Lê Lợi', customer_district = 'Quận 1',"
            + " customer_province = 'TP. Hồ Chí Minh', customer_phone = '0901234567',"
            + " pickup_window_start_at = now(), pickup_window_end_at = now() + interval '2 hours'"
            + " WHERE id = ?",
        pickup);
    shift(selfDropOff, "accepted_at", "8 days");
    shift(pickup, "accepted_at", "8 days");

    serviceOrderService.cancelFilmNotDeliveredOrders();

    assertThat(statusOf(selfDropOff)).isEqualTo("CANCELLED");
    assertThat(cancellationReason(selfDropOff))
        .startsWith(SystemCancellationReason.FILM_NOT_DELIVERED.label() + " — Quá 7 ngày");
    assertSystemAudit(selfDropOff, "ORDER_CANCELLED", "System: FILM_NOT_DELIVERED");
    assertThat(statusOf(pickup)).isEqualTo("AWAITING_FILM");
  }

  @Test
  @DisplayName("B1-19 SELF_DROP_OFF chưa tới hạn mang phim thì không bị huỷ")
  void selfDropOffNotYetDue_untouched() throws Exception {
    long orderId = createOrder("PAY_AT_LAB");
    accept(orderId);
    shift(orderId, "accepted_at", "6 days");

    serviceOrderService.cancelFilmNotDeliveredOrders();

    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");
  }

  // --- B1-16: tự đóng đơn DELIVERED ---

  @Test
  @DisplayName(
      "TC-SM05-16 DELIVERED quá N ngày → job tự đóng, có commission, audit autoClosed = true;"
          + " chạy lại không thêm commission; PAY_AT_LAB không bị đụng")
  void tcSm0516_deliveredOverdue_autoClosed() throws Exception {
    long online = createPaidOrderInProcessing();
    long payAtLab = createOrder("PAY_AT_LAB");
    markDelivered(online, "8 days");
    markDelivered(payAtLab, "8 days");
    clearInvocations(notificationService);

    serviceOrderService.autoCloseDeliveredOrders();

    assertThat(statusOf(online)).isEqualTo("CLOSED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT closed_at FROM service_orders WHERE id = ?", Instant.class, online))
        .isNotNull();
    assertThat(commissionCount(online)).isEqualTo(1);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT actor_account_id, reason, before_data ->> 'status' AS before_status,"
                + " after_data ->> 'status' AS after_status,"
                + " after_data ->> 'autoClosed' AS auto_closed"
                + " FROM audit_logs WHERE action = 'ORDER_CLOSED' AND target_id = ?",
            online);
    assertThat(audit.get("actor_account_id")).isNull();
    assertThat(audit.get("reason")).isEqualTo("System: ORDER_AUTO_CLOSE");
    assertThat(audit.get("before_status")).isEqualTo("DELIVERED");
    assertThat(audit.get("after_status")).isEqualTo("CLOSED");
    assertThat(audit.get("auto_closed")).isEqualTo("true");
    String expectedBody =
        "Đơn " + orderCode(online) + " đã tự đóng sau 7 ngày kể từ khi lab trả phim.";
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            any(),
            eq(expectedBody),
            any());
    verify(notificationService)
        .notify(eq(owner.getId()), eq(NotificationType.ORDER_STATUS), any(), eq(expectedBody), any());

    serviceOrderService.autoCloseDeliveredOrders();

    assertThat(commissionCount(online)).isEqualTo(1);
    assertThat(auditCount(online, "ORDER_CLOSED")).isEqualTo(1);
    // TODO(PAY_AT_LAB): UH-22 — đổi kỳ vọng khi có contract ghi nhận thu tiền tại lab.
    assertThat(statusOf(payAtLab)).isEqualTo("DELIVERED");
    assertThat(commissionCount(payAtLab)).isZero();
  }

  @Test
  @DisplayName("B1-16 DELIVERED chưa quá N ngày thì không tự đóng")
  void deliveredNotYetDue_untouched() throws Exception {
    long orderId = createPaidOrderInProcessing();
    markDelivered(orderId, "6 days");

    serviceOrderService.autoCloseDeliveredOrders();

    assertThat(statusOf(orderId)).isEqualTo("DELIVERED");
    assertThat(commissionCount(orderId)).isZero();
  }

  // --- helpers ---

  /** Lùi cột thời gian {@code column} của đơn về {@code now() - interval}. */
  private void shift(long orderId, String column, String interval) {
    jdbcTemplate.update(
        "UPDATE service_orders SET "
            + column
            + " = now() - interval '"
            + interval
            + "' WHERE id = ?",
        orderId);
  }

  /** Đặt đơn về {@code DELIVERED}, lab trả phim cách đây {@code ago}. */
  private void markDelivered(long orderId, String ago) {
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'DELIVERED', delivered_at = now() - interval '"
            + ago
            + "' WHERE id = ?",
        orderId);
  }

  private void assertSystemAudit(long orderId, String action, String reason) {
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT actor_account_id, reason FROM audit_logs WHERE action = ? AND target_id = ?",
            action,
            orderId);
    assertThat(audit.get("actor_account_id")).isNull();
    assertThat(audit.get("reason")).isEqualTo(reason);
  }

  /** Đơn ONLINE 1 cuộn đã thanh toán (giả lập IPN) → {@code AWAITING_LAB_CONFIRMATION}. */
  private long createPaidOrderAwaitingLab() throws Exception {
    long orderId = createOrder("ONLINE");
    markOrderPaid(orderId);
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_LAB_CONFIRMATION");
    return orderId;
  }

  /** Đơn ONLINE đã trả, lab nhận đơn, nhận phim, xác nhận ngày hẹn → {@code IN_PROCESSING}. */
  private long createPaidOrderInProcessing() throws Exception {
    long orderId = createPaidOrderAwaitingLab();
    accept(orderId);
    receiveAll(orderId).andExpect(status().isOk());
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    return orderId;
  }

  private void accept(long orderId) throws Exception {
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_FILM");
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
                  + " gateway_transaction_no = 'JOBTEST' WHERE id = ?",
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

  private long netPaid(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(sum(CASE WHEN direction = 'IN' THEN amount_vnd ELSE -amount_vnd END), 0)"
            + " FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
        Long.class,
        orderId);
  }

  private List<Long> refundAmounts(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT amount_vnd FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_REFUND'",
        Long.class,
        orderId);
  }

  private int pendingOrderPayments(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_PAYMENT'"
            + " AND status = 'PENDING'",
        Integer.class,
        orderId);
  }

  private int commissionCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM commissions WHERE service_order_id = ?", Integer.class, orderId);
  }

  private int auditCount(long orderId, String action) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = ? AND target_id = ?",
        Integer.class,
        action,
        orderId);
  }

  private String statusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String cancellationReason(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT cancellation_reason FROM service_orders WHERE id = ?", String.class, orderId);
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
