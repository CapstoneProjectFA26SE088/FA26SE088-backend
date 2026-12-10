package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.machine.CapacityProposal;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T-00 (hợp đồng chung) trên DB thật (schema test): {@link ServiceOrderService#cancelBySystem} và
 * UC72 khách chọn Huỷ khi đổi lịch.
 *
 * <p>Đơn ONLINE đã trả được dựng qua API: Photographer tạo đơn ONLINE → payment PENDING được đánh
 * dấu SUCCEEDED và phát {@link PaymentSucceededEvent} trong cùng transaction (như IPN) → lab nhận
 * đơn, nhận phim, xác nhận ngày hẹn → {@code IN_PROCESSING}. Máy của fixture không có giờ làm việc
 * nên {@code confirm} không ghi phân bổ; test chèn {@code order_capacity_allocations} bằng SQL để
 * kiểm việc nhả công suất. Thay đổi lịch ({@code machine_incidents}, {@code schedule_changes})
 * cũng chèn bằng SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CancelBySystemIntegrationTest {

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
    labId = fixture.createLab(owner, "Lab Huỷ Hệ Thống");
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
          "DELETE FROM schedule_changes WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update(
          "DELETE FROM machine_incidents WHERE machine_id IN"
              + " (SELECT id FROM machines WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update(
          "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- cancelBySystem ---

  @Test
  @DisplayName("T-00 cancelBySystem hoàn 100%, nhả công suất, audit")
  void cancelBySystem_inProcessingPaidOnline_refundsReleasesAndAudits() throws Exception {
    long orderId = createPaidOrderInProcessing();
    insertAllocation(orderId);
    long netPaid = netPaid(orderId);
    assertThat(netPaid).isPositive();
    clearInvocations(notificationService);

    serviceOrderService.cancelBySystem(
        orderId, SystemCancellationReason.NO_COMPATIBLE_MACHINE, "Máy C-41 hỏng");

    Map<String, Object> order =
        jdbcTemplate.queryForMap(
            "SELECT status, cancelled_at, cancelled_by_account_id, cancellation_reason,"
                + " cancellation_fee_vnd FROM service_orders WHERE id = ?",
            orderId);
    assertThat(order.get("status")).isEqualTo("CANCELLED");
    assertThat(order.get("cancelled_at")).isNotNull();
    assertThat(order.get("cancelled_by_account_id")).isNull();
    assertThat(order.get("cancellation_reason"))
        .isEqualTo(SystemCancellationReason.NO_COMPATIBLE_MACHINE.label() + " — Máy C-41 hỏng");
    assertThat(((Number) order.get("cancellation_fee_vnd")).longValue()).isZero();

    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    assertThat(netPaid(orderId)).isZero();
    assertThat(allocationCount(orderId)).isZero();
    verify(capacitySchedulingService).release(orderId);

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT reason AS note, before_data ->> 'status' AS before_status,"
                + " after_data ->> 'status' AS after_status,"
                + " after_data ->> 'refundVnd' AS refund"
                + " FROM audit_logs WHERE action = 'ORDER_CANCELLED' AND target_id = ?",
            orderId);
    assertThat(audit.get("note")).isEqualTo("System: NO_COMPATIBLE_MACHINE");
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("after_status")).isEqualTo("CANCELLED");
    assertThat(audit.get("refund")).isEqualTo(String.valueOf(netPaid));

    String code = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " đã bị huỷ"),
            contains("Số tiền đã thanh toán sẽ được hoàn lại."),
            any());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " đã bị huỷ"),
            contains("Hệ thống đã huỷ đơn"),
            any());
  }

  @Test
  @DisplayName("T-00 cancelBySystem idempotent")
  void cancelBySystem_twice_isIdempotent() throws Exception {
    long orderId = createPaidOrderInProcessing();

    serviceOrderService.cancelBySystem(orderId, SystemCancellationReason.LAB_NO_RESPONSE, null);
    serviceOrderService.cancelBySystem(orderId, SystemCancellationReason.LAB_NO_RESPONSE, null);

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(refundAmounts(orderId)).hasSize(1);
    assertThat(auditCount(orderId)).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM service_orders WHERE id = ?",
                String.class,
                orderId))
        .isEqualTo(SystemCancellationReason.LAB_NO_RESPONSE.label());
  }

  @Test
  @DisplayName("T-00 cancelBySystem từ chối đơn CLOSED")
  void cancelBySystem_closedOrder_returns409() throws Exception {
    long orderId = createOrder("PAY_AT_LAB");
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'CLOSED', closed_at = now() WHERE id = ?", orderId);

    assertThatThrownBy(
            () ->
                serviceOrderService.cancelBySystem(
                    orderId, SystemCancellationReason.LAB_NO_RESPONSE, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT));

    assertThat(statusOf(orderId)).isEqualTo("CLOSED");
    assertThat(auditCount(orderId)).isZero();
  }

  @Test
  @DisplayName("B1-04 cancelBySystem từ chối đơn READY_FOR_HANDOVER (BR-38)")
  void cancelBySystem_readyForHandover_returns409() throws Exception {
    assertCancelBySystemRejected("READY_FOR_HANDOVER", "status = 'READY_FOR_HANDOVER'");
  }

  @Test
  @DisplayName("B1-04 cancelBySystem từ chối đơn SUSPENDED (BR-36)")
  void cancelBySystem_suspended_returns409() throws Exception {
    assertCancelBySystemRejected(
        "SUSPENDED", "status = 'SUSPENDED', status_before_suspension = 'IN_PROCESSING'");
  }

  /** Đơn đã trả đang IN_PROCESSING, đổi trạng thái bằng SQL; cancelBySystem → 409, không đổi gì. */
  private void assertCancelBySystemRejected(String expectedStatus, String setClause)
      throws Exception {
    long orderId = createPaidOrderInProcessing();
    jdbcTemplate.update("UPDATE service_orders SET " + setClause + " WHERE id = ?", orderId);

    assertThatThrownBy(
            () ->
                serviceOrderService.cancelBySystem(
                    orderId, SystemCancellationReason.NO_COMPATIBLE_MACHINE, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT));

    assertThat(statusOf(orderId)).isEqualTo(expectedStatus);
    assertThat(refundAmounts(orderId)).isEmpty();
    assertThat(auditCount(orderId)).isZero();
  }

  @Test
  @DisplayName("T-00 cancelBySystem đơn AWAITING_PAYMENT: huỷ payment PENDING, không hoàn")
  void cancelBySystem_awaitingPayment_cancelsPendingPaymentWithoutRefund() throws Exception {
    long orderId = createOrder("ONLINE");
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_PAYMENT");
    assertThat(paymentCount(orderId, "PENDING")).isPositive();
    clearInvocations(notificationService);

    serviceOrderService.cancelBySystem(orderId, SystemCancellationReason.PAYMENT_EXPIRED, null);

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(paymentCount(orderId, "PENDING")).isZero();
    assertThat(paymentCount(orderId, "CANCELLED")).isPositive();
    assertThat(refundAmounts(orderId)).isEmpty();

    ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            anyString(),
            body.capture(),
            any());
    assertThat(body.getValue())
        .contains(SystemCancellationReason.PAYMENT_EXPIRED.label())
        .doesNotContain("hoàn lại");
    verify(notificationService, never())
        .notify(eq(owner.getId()), any(), any(), any(), any());
  }

  /**
   * TC-SM05-10 (UC69, UH-51, BR-58): đơn ONLINE đã trả ở {@code AWAITING_MACHINE_ASSIGNMENT}, mọi
   * máy của lab chuyển DOWN → lab xác nhận ngày hẹn: đơn {@code CANCELLED} do hệ thống
   * ({@code NO_COMPATIBLE_MACHINE}), hoàn 100%, audit {@code ORDER_CANCELLED}, báo hai bên.
   */
  @Test
  @DisplayName(
      "TC-SM05-10 & TC-F12-03 UC69 không còn máy ACTIVE tương thích -> CANCELLED, hoàn 100%, audit + thông báo")
  void tcSm0510_noCompatibleMachine_cancelsAndRefundsInFull() throws Exception {
    long orderId = createOrder("ONLINE");
    markOrderPaid(orderId);
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId).andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_MACHINE_ASSIGNMENT");
    long netPaid = netPaid(orderId);
    assertThat(netPaid).isPositive();
    jdbcTemplate.update("UPDATE machines SET status = 'DOWN' WHERE film_lab_id = ?", labId);
    // Máy fixture không có giờ làm việc nên propose() của domain machine đi nhánh dự phòng (luôn
    // khả thi); ghi đè bằng kết quả engine trả khi không có máy tương thích (UH-51).
    doReturn(
            new CapacityProposal(
                false,
                "Không có máy tráng phù hợp đang hoạt động cho quy trình và khổ phim đã chọn.",
                List.of(),
                null,
                null))
        .when(capacitySchedulingService)
        .propose(any());
    clearInvocations(notificationService);

    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    Map<String, Object> order =
        jdbcTemplate.queryForMap(
            "SELECT status, cancelled_by_account_id, cancellation_reason, cancellation_fee_vnd,"
                + " promised_return_at FROM service_orders WHERE id = ?",
            orderId);
    assertThat(order.get("status")).isEqualTo("CANCELLED");
    assertThat(order.get("cancelled_by_account_id")).isNull();
    assertThat((String) order.get("cancellation_reason"))
        .startsWith(SystemCancellationReason.NO_COMPATIBLE_MACHINE.label());
    assertThat(((Number) order.get("cancellation_fee_vnd")).longValue()).isZero();
    assertThat(order.get("promised_return_at")).isNull();
    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    assertThat(netPaid(orderId)).isZero();
    verify(capacitySchedulingService, never()).confirm(any(), any());

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT reason AS note, before_data ->> 'status' AS before_status,"
                + " after_data ->> 'status' AS after_status,"
                + " after_data ->> 'refundVnd' AS refund"
                + " FROM audit_logs WHERE action = 'ORDER_CANCELLED' AND target_id = ?",
            orderId);
    assertThat(audit.get("note")).isEqualTo("System: NO_COMPATIBLE_MACHINE");
    assertThat(audit.get("before_status")).isEqualTo("AWAITING_MACHINE_ASSIGNMENT");
    assertThat(audit.get("after_status")).isEqualTo("CANCELLED");
    assertThat(audit.get("refund")).isEqualTo(String.valueOf(netPaid));

    String code = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " đã bị huỷ"),
            contains("Số tiền đã thanh toán sẽ được hoàn lại."),
            any());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " đã bị huỷ"),
            contains("Hệ thống đã huỷ đơn"),
            any());
  }

  // --- UC72: khách chọn Huỷ / Chuyển lab khi đổi lịch ---

  @Test
  @DisplayName("TC-SM05-13 & TC-F14-03 khách chọn CANCEL khi đổi lịch thì đơn CANCELLED, hoàn 100%, không phí huỷ")
  void tcSm0513_answerCancel_cancelsAndRefunds() throws Exception {
    long orderId = createPaidOrderInProcessing();
    insertAllocation(orderId);
    long changeId = insertScheduleChange(orderId);
    long netPaid = netPaid(orderId);

    answer(orderId, changeId, "{\"choice\":\"CANCEL\",\"note\":\"Không chờ được\"}")
        .andExpect(status().isNoContent());

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM service_orders WHERE id = ?",
                String.class,
                orderId))
        .isEqualTo(
            SystemCancellationReason.SCHEDULE_CHANGE_DECLINED.label()
                + " — Thay đổi lịch #"
                + changeId);
    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cancellation_fee_vnd FROM service_orders WHERE id = ?", Long.class, orderId))
        .isZero();
    assertThat(allocationCount(orderId)).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT customer_choice FROM schedule_changes WHERE id = ?", String.class, changeId))
        .isEqualTo("CANCEL");
  }

  @Test
  @DisplayName("T-00 chọn TRANSFER trả 422, đơn không đổi")
  void answerTransfer_returns422AndChangesNothing() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId);

    answer(orderId, changeId, "{\"choice\":\"TRANSFER\"}")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_OPTION_NOT_SUPPORTED"));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    assertThat(refundAmounts(orderId)).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT customer_choice FROM schedule_changes WHERE id = ?", String.class, changeId))
        .isNull();
    verify(scheduleChangeService, never()).answer(any(), any(), any(), any());
  }

  // --- helpers ---

  /** Đơn ONLINE 1 cuộn đã thanh toán (giả lập IPN), lab nhận đơn, nhận phim, xác nhận ngày hẹn. */
  private long createPaidOrderInProcessing() throws Exception {
    long orderId = createOrder("ONLINE");
    markOrderPaid(orderId);
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_LAB_CONFIRMATION");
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
                  + " gateway_transaction_no = 'T00TEST' WHERE id = ?",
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

  /** UC71: sự cố máy làm ngày hẹn vượt cam kết, khách phải trả lời trong 48 giờ. */
  private long insertScheduleChange(long orderId) {
    long machineId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM machines WHERE film_lab_id = ? ORDER BY id LIMIT 1", Long.class, labId);
    long incidentId =
        jdbcTemplate.queryForObject(
            "INSERT INTO machine_incidents (machine_id, cause, unavailable_from,"
                + " machine_status_after, reported_by_account_id)"
                + " VALUES (?, 'MACHINE_FAILURE', now(), 'DOWN', ?) RETURNING id",
            Long.class,
            machineId,
            owner.getId());
    return jdbcTemplate.queryForObject(
        "INSERT INTO schedule_changes (service_order_id, machine_incident_id, step_applied,"
            + " old_promised_at, new_promised_at, requires_response, response_due_at)"
            + " VALUES (?, ?, 'RESCHEDULED', now(), now() + interval '10 days', true,"
            + " now() + interval '48 hours') RETURNING id",
        Long.class,
        orderId,
        incidentId);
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

  private ResultActions answer(long orderId, long changeId, String body) throws Exception {
    return mockMvc.perform(
        post(ORDERS_PATH + "/" + orderId + "/schedule-changes/" + changeId + "/answer")
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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

  private int paymentCount(long orderId, String paymentStatus) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_PAYMENT'"
            + " AND status = ?",
        Integer.class,
        orderId,
        paymentStatus);
  }

  private int allocationCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM order_capacity_allocations WHERE service_order_id = ?",
        Integer.class,
        orderId);
  }

  private int auditCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = 'ORDER_CANCELLED' AND target_id = ?",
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
