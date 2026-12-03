package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import com.fa26se088.filmlink.service.payment.PaymentService;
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
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-04 (UC60, BR-38, BR-25, BR-32) trên DB thật (schema test): Photographer huỷ đơn sau khi lab đã
 * nhận phim → phí {@code ORDER_CANCELLATION_FEE_RATE} (20%) số đã trả, hoàn phần còn lại, lab phải
 * trả phim ({@code filmReturnPending}); báo giá huỷ; lab ghi nhận trả phim cho đơn đã huỷ.
 *
 * <p>Đơn ONLINE 1 cuộn giá 200.000 (gói 170.000 + scan 30.000) được dựng qua API như {@code
 * CancelBySystemIntegrationTest}: payment PENDING → SUCCEEDED và phát {@link PaymentSucceededEvent}
 * trong cùng transaction (như IPN) → lab nhận đơn, nhận phim ({@code AWAITING_MACHINE_ASSIGNMENT})
 * → xác nhận ngày hẹn ({@code IN_PROCESSING}). Phân bổ công suất chèn bằng SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CancelAfterFilmReceiptIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final String REASON = "Tôi đổi ý, không cần tráng cuộn này nữa.";
  private static final long PAID = 200_000L;
  private static final long FEE = 40_000L;
  private static final long REFUND = 160_000L;

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ServiceOrderService serviceOrderService;
  @Autowired private PaymentService paymentService;

  @MockitoBean private NotificationService notificationService;

  // Cùng bộ bean override với CancelServiceOrderIntegrationTest để dùng lại ApplicationContext.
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
    labId = fixture.createLab(owner, "Lab Huỷ Sau Nhận Phim");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    package135Id =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 170_000, "ON_SALE");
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
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Huỷ có phí ---

  @Test
  @DisplayName("TC-F16-02 huỷ khi IN_PROCESSING: phí 40.000, hoàn 160.000, cần trả phim")
  void tcF1602_cancelInProcessing_feeRefundAndFilmReturn() throws Exception {
    long orderId = createPaidOrderInProcessing();
    insertAllocation(orderId);
    assertThat(netPaid(orderId)).isEqualTo(PAID);
    clearInvocations(notificationService);

    cancel(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.cancellationFeeVnd").value(FEE))
        .andExpect(jsonPath("$.filmReturnPending").value(true));

    assertThat(cancellationFee(orderId)).isEqualTo(FEE);
    assertThat(refundAmounts(orderId)).containsExactly(REFUND);
    assertThat(allocationCount(orderId)).isZero();
    verify(capacitySchedulingService).release(orderId);
    getMyOrder(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.filmReturnPending").value(true));

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT before_data ->> 'status' AS before_status,"
                + " after_data ->> 'cancellationFeeVnd' AS fee,"
                + " after_data ->> 'refundVnd' AS refund,"
                + " after_data ->> 'feeRatePercent' AS rate"
                + " FROM audit_logs WHERE action = 'ORDER_CANCELLED' AND target_id = ?",
            orderId);
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("fee")).isEqualTo(String.valueOf(FEE));
    assertThat(audit.get("refund")).isEqualTo(String.valueOf(REFUND));
    assertThat(Double.parseDouble((String) audit.get("rate"))).isEqualTo(20d);

    String code = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " cần trả lại phim"),
            contains("Vui lòng trả lại 1 cuộn phim cho khách"),
            any());
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " cần trả lại phim"),
            contains("nhận lại phim"),
            any());
  }

  @Test
  @DisplayName("TC-SM05-21 huỷ khi AWAITING_MACHINE_ASSIGNMENT: hoàn đã trả trừ 20%")
  void tcSm0521_cancelAwaitingMachineAssignment() throws Exception {
    long orderId = createPaidOrderReceived();
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_MACHINE_ASSIGNMENT");

    cancel(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.cancellationFeeVnd").value(FEE));

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(refundAmounts(orderId)).containsExactly(PAID - PAID * 20 / 100);
  }

  @Test
  @DisplayName("TC-SM05-22 huỷ khi IN_PROCESSING: hoàn đã trả trừ 20%")
  void tcSm0522_cancelInProcessing() throws Exception {
    long orderId = createPaidOrderInProcessing();

    cancel(orderId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(cancellationFee(orderId)).isEqualTo(PAID * 20 / 100);
    assertThat(refundAmounts(orderId)).containsExactly(PAID - PAID * 20 / 100);
    assertThat(netPaid(orderId)).isEqualTo(FEE);
  }

  @Test
  @DisplayName("B1-04 huỷ khi AWAITING_TOP_UP: huỷ link ORDER_TOP_UP PENDING, phí tính trên số đã trả")
  void cancelAwaitingTopUp_cancelsPendingTopUp() throws Exception {
    long orderId = createPaidOrderInProcessing();
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'AWAITING_TOP_UP' WHERE id = ?", orderId);
    paymentService.createOrderTopUp(orderId, photographer.getId(), 50_000L, "127.0.0.1");
    assertThat(topUpStatuses(orderId)).containsExactly("PENDING");

    cancel(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.cancellationFeeVnd").value(FEE));

    assertThat(topUpStatuses(orderId)).containsExactly("CANCELLED");
    assertThat(cancellationFee(orderId)).isEqualTo(FEE);
    assertThat(refundAmounts(orderId)).containsExactly(REFUND);
  }

  // --- Không huỷ được ---

  @Test
  @DisplayName("TC-F16-03 huỷ khi READY_FOR_HANDOVER bị từ chối, gợi ý khiếu nại")
  void tcF1603_cancelReadyForHandover_rejected() throws Exception {
    long orderId = createPaidOrderInProcessing();
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'READY_FOR_HANDOVER' WHERE id = ?", orderId);

    cancel(orderId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"))
        .andExpect(jsonPath("$.detail", containsString("khiếu nại")));

    assertThat(statusOf(orderId)).isEqualTo("READY_FOR_HANDOVER");
    assertThat(refundAmounts(orderId)).isEmpty();
  }

  @Test
  @DisplayName("TC-SM05-19 huỷ đơn CLOSED bị từ chối, không tạo refund")
  void tcSm0519_cancelClosed_rejected() throws Exception {
    long orderId = createPaidOrderInProcessing();
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'CLOSED', closed_at = now() WHERE id = ?", orderId);

    quote(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cancellable").value(false))
        .andExpect(jsonPath("$.reasonIfNot", containsString("khiếu nại")))
        .andExpect(jsonPath("$.refundVnd").value(0));
    cancel(orderId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));

    assertThat(statusOf(orderId)).isEqualTo("CLOSED");
    assertThat(refundAmounts(orderId)).isEmpty();
  }

  // --- Báo giá huỷ ---

  @Test
  @DisplayName("B1-04 cancellation-quote khớp số tiền huỷ thật")
  void quoteMatchesActualCancellation() throws Exception {
    long orderId = createPaidOrderInProcessing();

    String body =
        quote(orderId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cancellable").value(true))
            .andExpect(jsonPath("$.reasonIfNot", nullValue()))
            .andExpect(jsonPath("$.netPaidVnd").value(PAID))
            .andExpect(jsonPath("$.feeRatePercent").value(20.0))
            .andExpect(jsonPath("$.feeVnd").value(FEE))
            .andExpect(jsonPath("$.refundVnd").value(REFUND))
            .andExpect(jsonPath("$.filmReturnRequired").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    assertThat(refundAmounts(orderId)).isEmpty();

    cancel(orderId).andExpect(status().isOk());

    long quotedFee = ((Number) JsonPath.read(body, "$.feeVnd")).longValue();
    long quotedRefund = ((Number) JsonPath.read(body, "$.refundVnd")).longValue();
    assertThat(cancellationFee(orderId)).isEqualTo(quotedFee);
    assertThat(refundAmounts(orderId)).containsExactly(quotedRefund);
  }

  @Test
  @DisplayName("B1-04 cancellation-quote đơn của Photographer khác trả 404")
  void quoteOtherPhotographer_returns404() throws Exception {
    long orderId = createOrder();
    UserAccount other = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);

    mockMvc
        .perform(
            get(ORDERS_PATH + "/" + orderId + "/cancellation-quote")
                .header(HttpHeaders.AUTHORIZATION, bearer(other)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
  }

  // --- Trả phim sau khi huỷ ---

  @Test
  @DisplayName("B1-04 lab trả phim sau khi huỷ: ghi COLLECTED_AT_LAB, đơn vẫn CANCELLED, hết pending")
  void labReturnsFilmAfterCancellation() throws Exception {
    long orderId = createPaidOrderInProcessing();
    cancel(orderId).andExpect(status().isOk());
    mockMvc
        .perform(
            get(LAB_ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.filmReturnPending").value(true));
    clearInvocations(notificationService);

    returnFilm(orderId, false, 1)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.deliveredAt", nullValue()))
        .andExpect(jsonPath("$.filmReturnPending").value(false));

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT delivered_at FROM service_orders WHERE id = ?", Object.class, orderId))
        .isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT roll_count FROM film_handovers WHERE service_order_id = ?"
                    + " AND handover_point = 'COLLECTED_AT_LAB'",
                Integer.class,
                orderId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT after_data ->> 'returnedAfterCancellation' FROM audit_logs"
                    + " WHERE action = 'ORDER_FILM_RETURNED' AND target_id = ?",
                String.class,
                orderId))
        .isEqualTo("true");
    getMyOrder(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.filmReturnPending").value(false));
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đã trả lại phim của đơn " + orderCode(orderId)),
            any(),
            any());

    returnFilm(orderId, false, 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));
    assertThat(collectedCount(orderId)).isEqualTo(1);
  }

  @Test
  @DisplayName("B1-04 lab chọn giữ âm bản cho đơn đã huỷ → 400")
  void keepNegativesForCancelledOrder_returns400() throws Exception {
    long orderId = createPaidOrderInProcessing();
    cancel(orderId).andExpect(status().isOk());

    returnFilm(orderId, true, 1)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

    assertThat(collectedCount(orderId)).isZero();
    getMyOrder(orderId).andExpect(jsonPath("$.filmReturnPending").value(true));
  }

  @Test
  @DisplayName("B1-04 trả phim cho đơn huỷ trước khi lab nhận phim → 409")
  void returnFilmForOrderCancelledBeforeReceipt_returns409() throws Exception {
    long orderId = createOrder();
    markOrderPaid(orderId);
    cancel(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.filmReturnPending").value(false));

    returnFilm(orderId, false, 1)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));
    assertThat(refundAmounts(orderId)).containsExactly(PAID);
  }

  // --- cancelBySystem ---

  @Test
  @DisplayName("B1-04 cancelBySystem sau khi nhận phim: phí 0, hoàn 100%, cần trả phim")
  void cancelBySystemAfterReceipt_fullRefundAndFilmReturnPending() throws Exception {
    long orderId = createPaidOrderInProcessing();
    clearInvocations(notificationService);

    serviceOrderService.cancelBySystem(
        orderId, SystemCancellationReason.NO_COMPATIBLE_MACHINE, "Máy C-41 hỏng");

    assertThat(cancellationFee(orderId)).isZero();
    assertThat(refundAmounts(orderId)).containsExactly(PAID);
    getMyOrder(orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.cancellationFeeVnd").value(0))
        .andExpect(jsonPath("$.filmReturnPending").value(true));
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + orderCode(orderId) + " cần trả lại phim"),
            contains("ghi nhận trả phim kèm ảnh"),
            any());
  }

  // --- helpers ---

  /** Đơn ONLINE 1 cuộn đã thanh toán, lab nhận đơn và nhận phim → AWAITING_MACHINE_ASSIGNMENT. */
  private long createPaidOrderReceived() throws Exception {
    long orderId = createOrder();
    markOrderPaid(orderId);
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_LAB_CONFIRMATION");
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId).andExpect(status().isOk());
    return orderId;
  }

  /** Như {@link #createPaidOrderReceived()} rồi lab xác nhận ngày hẹn → IN_PROCESSING. */
  private long createPaidOrderInProcessing() throws Exception {
    long orderId = createPaidOrderReceived();
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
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
                  + " gateway_transaction_no = 'B104TEST' WHERE id = ?",
              paymentId);
          eventPublisher.publishEvent(
              new PaymentSucceededEvent(
                  paymentId, PaymentPurpose.ORDER_PAYMENT, orderId, null, amount, Instant.now()));
        });
  }

  private void insertAllocation(long orderId) {
    jdbcTemplate.update(
        "INSERT INTO order_capacity_allocations (service_order_id, film_lab_id, work_date,"
            + " film_process_id, film_format_id, service_tier, roll_count, order_received_at)"
            + " VALUES (?, ?, current_date, ?, ?, 'STANDARD', 1, now())",
        orderId,
        labId,
        fixture.catalogId("film_processes", "C41"),
        format135Id);
    assertThat(allocationCount(orderId)).isEqualTo(1);
  }

  /** Đơn ONLINE, SELF_DROP_OFF, Standard, 1 cuộn 135 C-41 Kodak Gold 200, scan M = 200.000. */
  private long createOrder() throws Exception {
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
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"ONLINE","rolls":[
         {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,
          "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}]}
        """
            .formatted(UUID.randomUUID(), labId, goldId, format135Id, package135Id, scanOptionId);
    String response =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.estimatedTotalVnd").value(PAID))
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

  private ResultActions returnFilm(long orderId, boolean keepNegatives, int photoCount)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/film-return");
    request.file(
        new MockMultipartFile(
            "data",
            "",
            MediaType.APPLICATION_JSON_VALUE,
            ("{\"keepNegativesAtLab\":" + keepNegatives + ",\"note\":\"Trả phim sau huỷ\"}")
                .getBytes(StandardCharsets.UTF_8)));
    for (int i = 0; i < photoCount; i++) {
      request.file(new MockMultipartFile("photos", "ret" + i + ".jpg", "image/jpeg", jpeg()));
    }
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private ResultActions cancel(long orderId) throws Exception {
    return mockMvc.perform(
        post(ORDERS_PATH + "/" + orderId + "/cancel")
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"" + REASON + "\"}"));
  }

  private ResultActions quote(long orderId) throws Exception {
    return mockMvc.perform(
        get(ORDERS_PATH + "/" + orderId + "/cancellation-quote")
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer)));
  }

  private ResultActions getMyOrder(long orderId) throws Exception {
    return mockMvc.perform(
        get(ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)));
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

  private List<String> topUpStatuses(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT status FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_TOP_UP'",
        String.class,
        orderId);
  }

  private long cancellationFee(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT cancellation_fee_vnd FROM service_orders WHERE id = ?", Long.class, orderId);
  }

  private int allocationCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM order_capacity_allocations WHERE service_order_id = ?",
        Integer.class,
        orderId);
  }

  private int collectedCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM film_handovers WHERE service_order_id = ?"
            + " AND handover_point = 'COLLECTED_AT_LAB'",
        Integer.class,
        orderId);
  }

  private String statusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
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
