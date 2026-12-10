package com.fa26se088.filmlink.controller.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.payment.PaymentGatewayClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.PaymentExpiryJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import com.jayway.jsonpath.JsonPath;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kiểm thử tích hợp đầu-cuối {@code ServiceOrder ↔ Payment (VNPay)} (F-17, UC30, WF-01 bước 1–3)
 * trên PostgreSQL 18 thật với {@code VnPayGatewayClient} và chữ ký HMAC-SHA512 chuẩn VNPay 2.1.0.
 */
@SpringBootTest(
    properties = {
      "filmlink.payment.provider=vnpay",
      "filmlink.vnpay.tmn-code=TESTTMN1",
      "filmlink.vnpay.hash-secret=test-vnpay-hmac-key-for-f17-integration",
      "filmlink.vnpay.pay-url=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
      "filmlink.vnpay.return-url=http://localhost:5173/payment/vnpay-return"
    })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderPaymentVnPayIntegrationTest {

  private static final String TEST_HMAC_KEY = "test-vnpay-hmac-key-for-f17-integration";
  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String PAYMENTS_PATH = "/api/v1/payments";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private PaymentExpiryJob paymentExpiryJob;
  @Autowired private ServiceOrderService serviceOrderService;

  @MockitoBean private NotificationService notificationService;
  @MockitoSpyBean private PaymentGatewayClient paymentGatewayClient;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long scanLId;
  private long format135Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab VNPay F17");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.insertScanOption(packageId, "L", 50_000);
    scanLId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options"
                + " WHERE service_package_id = ? AND resolution_label = 'L'",
            Long.class,
            packageId);
    fixture.setAcceptingOrders(labId, true);
    format135Id = fixture.catalogId("film_formats", "135");
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      String paymentIds = "SELECT id FROM payments WHERE service_order_id IN (" + orderIds + ")";
      transactionTemplate.executeWithoutResult(
          tx -> {
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " DISABLE TRIGGER payment_gateway_events_append_only");
            jdbcTemplate.update(
                "DELETE FROM payment_gateway_events WHERE payment_id IN ("
                    + paymentIds
                    + ") OR transaction_code IN (SELECT transaction_code FROM payments"
                    + " WHERE service_order_id IN ("
                    + orderIds
                    + ")) OR transaction_code LIKE 'F17%'");
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " ENABLE TRIGGER payment_gateway_events_append_only");
          });
      jdbcTemplate.update(
          "DELETE FROM payments WHERE service_order_id IN ("
              + orderIds
              + ") AND refunded_payment_id IS NOT NULL");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName("TC-SM08-01 UC30 create ONLINE order -> PENDING payment and VNPay URL returned")
  void tcSm0801_createOnlineOrder_createsPendingPaymentAndVnPayUrl() throws Exception {
    MvcResult created =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(onlineOrderJson(UUID.randomUUID(), 2)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
            .andExpect(jsonPath("$.estimatedTotalVnd").value(220_000))
            .andExpect(jsonPath("$.payment.paymentId", notNullValue()))
            .andExpect(jsonPath("$.payment.transactionCode", notNullValue()))
            .andExpect(
                jsonPath(
                    "$.payment.paymentUrl",
                    startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?")))
            .andExpect(jsonPath("$.payment.paymentUrl", containsString("vnp_Amount=22000000")))
            .andExpect(jsonPath("$.payment.paymentUrl", containsString("vnp_SecureHash=")))
            .andReturn();

    String body = created.getResponse().getContentAsString(StandardCharsets.UTF_8);
    long orderId = ((Number) JsonPath.read(body, "$.id")).longValue();
    String txnRef = JsonPath.read(body, "$.payment.transactionCode");

    mockMvc
        .perform(
            get(ORDERS_PATH + "/" + orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
        .andExpect(jsonPath("$.payment.transactionCode").value(txnRef))
        .andExpect(jsonPath("$.payment.status").value("PENDING"))
        .andExpect(jsonPath("$.payment.amountVnd").value(220_000))
        .andExpect(jsonPath("$.payment.netPaidVnd").value(0))
        .andExpect(jsonPath("$.payment.paymentUrl", startsWith("https://sandbox.vnpayment.vn")));

    mockMvc
        .perform(
            get(PAYMENTS_PATH + "/by-order/" + orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].transactionCode").value(txnRef))
        .andExpect(jsonPath("$[0].status").value("PENDING"))
        .andExpect(jsonPath("$[0].paymentUrl", startsWith("https://sandbox.vnpayment.vn")));
  }

  @Test
  @DisplayName("TC-SM08-04 job: không có IPN trong hạn thì payment EXPIRED, đơn vẫn chờ thanh toán")
  void tcSm0804_expiryJob_marksStalePendingPaymentExpired() throws Exception {
    MvcResult created =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(onlineOrderJson(UUID.randomUUID(), 2)))
            .andExpect(status().isCreated())
            .andReturn();
    long orderId =
        ((Number)
                JsonPath.read(created.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id"))
            .longValue();

    // Còn hạn: job không đổi gì.
    paymentExpiryJob.run();
    assertThat(paymentStatusOf(orderId)).isEqualTo("PENDING");

    jdbcTemplate.update(
        "UPDATE payments SET payment_url_expires_at = now() - interval '1 minute'"
            + " WHERE service_order_id = ?",
        orderId);

    paymentExpiryJob.run();

    assertThat(paymentStatusOf(orderId)).isEqualTo("EXPIRED");
    // UH-18: đơn dịch vụ không bị huỷ bởi job này.
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, orderId))
        .isEqualTo("AWAITING_PAYMENT");

    // Chạy lại: không đổi thêm.
    paymentExpiryJob.run();
    assertThat(paymentStatusOf(orderId)).isEqualTo("EXPIRED");
  }

  private String paymentStatusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM payments WHERE service_order_id = ?", String.class, orderId);
  }

  @Test
  @DisplayName("TC-SM08-02 UC30 valid VNPay IPN -> payment SUCCEEDED")
  void tcSm0802_validVnPayIpn_marksPaymentSucceeded() throws Exception {
    CreatedOrder order = createOnlineOrder(1); // 110,000 VND

    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "00", "00", "VNP10001"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    mockMvc
        .perform(
            get(PAYMENTS_PATH + "/by-code/" + order.txnRef())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"))
        .andExpect(jsonPath("$.gatewayTransactionNo").value("VNP10001"))
        .andExpect(jsonPath("$.succeededAt", notNullValue()));
  }

  @Test
  @DisplayName(
      "TC-F17-01 Online order 220,000 VND paid via VNPay IPN -> payment SUCCEEDED and order"
          + " AWAITING_LAB_CONFIRMATION")
  void tcF1701_onlineOrderPaidViaVnPayIpn_transitionsOrderAndHandlesDuplicateIpn()
      throws Exception {
    CreatedOrder order = createOnlineOrder(2); // 220,000 VND
    clearInvocations(notificationService);

    // 1. VNPay gọi IPN lần 1 -> RspCode 00, Payment SUCCEEDED, Order -> AWAITING_LAB_CONFIRMATION
    mockMvc
        .perform(signedIpnGet(order.txnRef(), 220_000L, "00", "00", "VNP220000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"))
        .andExpect(jsonPath("$.Message").value("Confirm Success"));

    // 2. VNPay gọi lặp lại đúng IPN đó lần 2 -> không lỗi unique event, trả RspCode 02
    mockMvc
        .perform(signedIpnGet(order.txnRef(), 220_000L, "00", "00", "VNP220000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("02"));

    // 3. Trình duyệt redirect về /vnpay/return -> trả thông tin đơn & trạng thái SUCCEEDED
    mockMvc
        .perform(signedReturnGet(order.txnRef(), 220_000L, "00", "00", "VNP220000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.serviceOrderId").value(order.orderId()))
        .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"));

    // 4. GET /api/v1/orders/{id} phản ánh trạng thái AWAITING_LAB_CONFIRMATION & payment SUCCEEDED
    mockMvc
        .perform(
            get(ORDERS_PATH + "/" + order.orderId())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_LAB_CONFIRMATION"))
        .andExpect(jsonPath("$.payment.status").value("SUCCEEDED"))
        .andExpect(jsonPath("$.payment.netPaidVnd").value(220_000));

    Map<String, Object> dbOrder =
        jdbcTemplate.queryForMap(
            "SELECT status, lab_response_due_at FROM service_orders WHERE id = ?",
            order.orderId());
    assertThat(dbOrder.get("status")).isEqualTo("AWAITING_LAB_CONFIRMATION");
    assertThat(dbOrder.get("lab_response_due_at")).isNotNull();

    verify(notificationService)
        .notify(eq(owner.getId()), eq(NotificationType.ORDER_STATUS), contains("SO"), any(), any());
  }

  /**
   * TC-SM05-03 (UC30, BR-17): đơn AWAITING_PAYMENT, VNPay IPN thật qua endpoint báo trả đủ → đơn
   * AWAITING_LAB_CONFIRMATION, có audit {@code ORDER_PAID} (before/after status, paymentId, số
   * tiền) và thông báo cho chủ lab.
   */
  @Test
  @DisplayName(
      "TC-SM05-03 IPN trả đủ: AWAITING_PAYMENT -> AWAITING_LAB_CONFIRMATION, audit ORDER_PAID,"
          + " báo lab")
  void tcSm0503_ipnPaidInFull_movesToLabConfirmationWithAuditAndLabNotification()
      throws Exception {
    CreatedOrder order = createOnlineOrder(1); // 110,000 VND
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, order.orderId()))
        .isEqualTo("AWAITING_PAYMENT");
    clearInvocations(notificationService);

    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "00", "00", "VNP503"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, order.orderId()))
        .isEqualTo("AWAITING_LAB_CONFIRMATION");
    Long paymentId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
            Long.class,
            order.orderId());
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT outcome, before_data ->> 'status' AS before_status,"
                + " after_data ->> 'status' AS after_status,"
                + " after_data ->> 'paymentId' AS payment_id,"
                + " after_data ->> 'amountVnd' AS amount"
                + " FROM audit_logs WHERE action = 'ORDER_PAID' AND target_type = 'SERVICE_ORDER'"
                + " AND target_id = ?",
            order.orderId());
    assertThat(audit.get("outcome")).isEqualTo("SUCCESS");
    assertThat(audit.get("before_status")).isEqualTo("AWAITING_PAYMENT");
    assertThat(audit.get("after_status")).isEqualTo("AWAITING_LAB_CONFIRMATION");
    assertThat(audit.get("payment_id")).isEqualTo(String.valueOf(paymentId));
    assertThat(audit.get("amount")).isEqualTo("110000");

    String code =
        jdbcTemplate.queryForObject(
            "SELECT order_code FROM service_orders WHERE id = ?", String.class, order.orderId());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn mới " + code),
            contains("Vui lòng nhận hoặc từ chối đơn"),
            any());
  }

  @Test
  @DisplayName("Khách huỷ trên VNPay (24 -> FAILED) tạo lại được link mới; huỷ đơn đã trả tiền hoàn 100%")
  void recreateUrlAfterFailedAndRefundOnCancelPaidOrder() throws Exception {
    CreatedOrder order = createOnlineOrder(2); // 220,000 VND

    // Lần 1: khách bấm huỷ trên cổng VNPay (ResponseCode = 24) -> Payment FAILED, đơn vẫn AWAITING_PAYMENT
    mockMvc
        .perform(signedIpnGet(order.txnRef(), 220_000L, "24", "02", "VNPFAIL01"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    // Khách bấm "Thanh toán lại" -> sinh lượt PENDING mới
    MvcResult retried =
        mockMvc
            .perform(
                post(PAYMENTS_PATH + "/by-order/" + order.orderId() + "/payment-url")
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.paymentUrl", startsWith("https://sandbox.vnpayment.vn")))
            .andReturn();
    String secondTxnRef =
        JsonPath.read(
            retried.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.transactionCode");
    assertThat(secondTxnRef).isNotEqualTo(order.txnRef());

    // Thanh toán thành công ở lượt 2 -> đơn sang AWAITING_LAB_CONFIRMATION
    mockMvc
        .perform(signedIpnGet(secondTxnRef, 220_000L, "00", "00", "VNPOK02"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    // Khách huỷ đơn trước khi Lab nhận phim (BR-38) -> hoàn tiền 100% (ORDER_REFUND, OUT, 220,000)
    mockMvc
        .perform(
            post(ORDERS_PATH + "/" + order.orderId() + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Đổi lịch chụp nên chưa tráng bộ phim này.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.payment.netPaidVnd").value(0));

    mockMvc
        .perform(
            get(PAYMENTS_PATH + "/by-order/" + order.orderId())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(3)));
  }

  // --- Report 5 Round 1 đợt 1 ---

  /** TC-F17-02: IPN hợp lệ chữ ký nhưng số tiền 200.000 ≠ 220.000 → FAILED, RspCode 04. */
  @Test
  @DisplayName("TC-F17-02 IPN sai số tiền (200,000 / 220,000) -> payment FAILED, đơn không đổi,"
      + " RspCode 04")
  void tcF1702_ipnWithWrongAmount_failsPaymentAndKeepsOrder() throws Exception {
    CreatedOrder order = createOnlineOrder(2); // 220,000 VND
    clearInvocations(notificationService);

    mockMvc
        .perform(signedIpnGet(order.txnRef(), 200_000L, "00", "00", "VNPAMT01"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("04"));

    assertThat(paymentStatusOf(order.orderId())).isEqualTo("FAILED");
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_PAYMENT");
    assertThat(paymentAuditCount(order.orderId(), "PAYMENT_FAILED")).isEqualTo(1);
    verify(notificationService, never())
        .notify(eq(owner.getId()), any(), any(), any(), any());
  }

  /**
   * TC-F17-03: IPN sai chữ ký → RspCode 97, không đổi gì; quá hạn link (đồng hồ + 16 phút) job
   * PaymentExpiryJob → EXPIRED; job huỷ đơn chưa thanh toán (UH-18, sau
   * UNPAID_ORDER_AUTO_CANCEL_HOURS) → đơn CANCELLED.
   */
  @Test
  @DisplayName("TC-F17-03 IPN sai chữ ký -> 97 không đổi; job hết hạn -> payment EXPIRED, đơn"
      + " CANCELLED")
  void tcF1703_tamperedIpnThenExpiryJobs() throws Exception {
    CreatedOrder order = createOnlineOrder(2);

    mockMvc
        .perform(tamperedIpnGet(order.txnRef(), 220_000L))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("97"));
    assertThat(paymentStatusOf(order.orderId())).isEqualTo("PENDING");
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_PAYMENT");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT is_signature_valid FROM payment_gateway_events WHERE transaction_code = ?",
                Boolean.class,
                order.txnRef()))
        .isFalse();

    // Đồng hồ + 16 phút: link 15 phút đã hết hạn.
    jdbcTemplate.update(
        "UPDATE payments SET payment_url_expires_at = now() - interval '1 minute'"
            + " WHERE service_order_id = ?",
        order.orderId());
    paymentExpiryJob.run();
    assertThat(paymentStatusOf(order.orderId())).isEqualTo("EXPIRED");

    // Payment EXPIRED nhưng đơn chưa quá UNPAID_ORDER_AUTO_CANCEL_HOURS → job chưa huỷ.
    serviceOrderService.cancelUnpaidOverdueOrders();
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_PAYMENT");

    // UH-18: lùi created_at quá UNPAID_ORDER_AUTO_CANCEL_HOURS (đọc tham số thật) rồi chạy job.
    int cancelHours =
        Integer.parseInt(
            jdbcTemplate.queryForObject(
                "SELECT param_value FROM system_parameters"
                    + " WHERE param_key = 'UNPAID_ORDER_AUTO_CANCEL_HOURS'",
                String.class));
    jdbcTemplate.update(
        "UPDATE service_orders SET created_at = now() - make_interval(hours => ?)"
            + " - interval '1 minute' WHERE id = ?",
        cancelHours,
        order.orderId());
    serviceOrderService.cancelUnpaidOverdueOrders();
    assertThat(orderStatusOf(order.orderId())).isEqualTo("CANCELLED");
    assertThat(paymentStatusOf(order.orderId())).isEqualTo("EXPIRED");
  }

  /**
   * TC-NFR-03: cùng một IPN hợp lệ gửi 3 lần → đúng 1 payment SUCCEEDED, lần 2–3 trả 02 (đã xác
   * nhận). Theo thiết kế DB ({@code uq_payment_gateway_events_dedup}) sự kiện trùng không ghi thêm
   * dòng: còn đúng 1 dòng {@code payment_gateway_events}.
   */
  @Test
  @DisplayName("TC-NFR-03 cùng IPN hợp lệ gửi 3 lần -> đúng 1 SUCCEEDED, 2 lần sau bị bỏ qua là"
      + " trùng")
  void tcNfr03_sameValidIpnThreeTimes_exactlyOneSucceeded() throws Exception {
    CreatedOrder order = createOnlineOrder(2);

    List<String> codes = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      MvcResult res =
          mockMvc
              .perform(signedIpnGet(order.txnRef(), 220_000L, "00", "00", "VNPNFR03"))
              .andExpect(status().isOk())
              .andReturn();
      codes.add(JsonPath.read(res.getResponse().getContentAsString(), "$.RspCode"));
    }

    assertThat(codes).containsExactly("00", "02", "02");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
                Integer.class,
                order.orderId()))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payment_gateway_events WHERE transaction_code = ?",
                Integer.class,
                order.txnRef()))
        .isEqualTo(1);
    assertThat(paymentAuditCount(order.orderId(), "PAYMENT_SUCCEEDED")).isEqualTo(1);
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_LAB_CONFIRMATION");
  }

  /** TC-SM08-03 (UC30): IPN báo mã lỗi (51 – không đủ số dư) → FAILED, audit PAYMENT_FAILED. */
  @Test
  @DisplayName("TC-SM08-03 UC30 IPN mã lỗi -> payment FAILED, audit PAYMENT_FAILED, đơn không đổi")
  void tcSm0803_ipnFailureCode_marksPaymentFailed() throws Exception {
    CreatedOrder order = createOnlineOrder(1);

    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "51", "02", "VNPSM0803"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    Map<String, Object> payment =
        jdbcTemplate.queryForMap(
            "SELECT status, failure_reason, gateway_response_code FROM payments"
                + " WHERE service_order_id = ?",
            order.orderId());
    assertThat(payment.get("status")).isEqualTo("FAILED");
    assertThat(payment.get("gateway_response_code")).isEqualTo("51");
    assertThat((String) payment.get("failure_reason")).contains("51");
    assertThat(paymentAuditCount(order.orderId(), "PAYMENT_FAILED")).isEqualTo(1);
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_PAYMENT");
  }

  /** TC-SM08-05: huỷ đơn trước khi trả → payment PENDING thành CANCELLED, audit, không hoàn. */
  @Test
  @DisplayName("TC-SM08-05 huỷ đơn trước khi thanh toán -> payment CANCELLED, audit"
      + " PAYMENT_CANCELLED, không hoàn tiền")
  void tcSm0805_cancelOrderBeforePayment_cancelsPendingPayment() throws Exception {
    CreatedOrder order = createOnlineOrder(1);
    clearInvocations(notificationService);

    mockMvc
        .perform(
            post(ORDERS_PATH + "/" + order.orderId() + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Đổi ý, chưa muốn tráng cuộn này nữa.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    assertThat(paymentStatusOf(order.orderId())).isEqualTo("CANCELLED");
    assertThat(paymentAuditCount(order.orderId(), "PAYMENT_CANCELLED")).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payments WHERE service_order_id = ?"
                    + " AND purpose = 'ORDER_REFUND'",
                Integer.class,
                order.orderId()))
        .isZero();
    // Khách tự huỷ đơn chưa tới lab: hiện không gửi thông báo nào (ghi trong báo cáo).
  }

  /**
   * TC-SM08-06 (UH-24): khách huỷ đơn đã trả, cổng hoàn tiền tự động lỗi → khoản hoàn {@code
   * AWAITING_MANUAL} chờ Admin, audit PAYMENT_REFUNDED, đơn vẫn huỷ và chủ lab được báo huỷ.
   */
  @Test
  @DisplayName("TC-SM08-06 hoàn tiền tự động lỗi (UH-24) -> refund AWAITING_MANUAL, audit"
      + " PAYMENT_REFUNDED")
  void tcSm0806_gatewayRefundFails_refundAwaitingManual() throws Exception {
    CreatedOrder order = createOnlineOrder(1);
    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "00", "00", "VNPSM0806"))
        .andExpect(jsonPath("$.RspCode").value("00"));
    doThrow(new IllegalStateException("VNPay refund API timeout"))
        .when(paymentGatewayClient)
        .refund(anyString(), any(), anyLong(), anyString());
    clearInvocations(notificationService);

    mockMvc
        .perform(
            post(ORDERS_PATH + "/" + order.orderId() + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Đổi lịch chụp nên chưa tráng bộ phim này.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    Map<String, Object> refund =
        jdbcTemplate.queryForMap(
            "SELECT id, status, amount_vnd, failure_reason FROM payments"
                + " WHERE service_order_id = ? AND purpose = 'ORDER_REFUND'",
            order.orderId());
    assertThat(refund.get("status")).isEqualTo("AWAITING_MANUAL");
    assertThat(((Number) refund.get("amount_vnd")).longValue()).isEqualTo(110_000L);
    assertThat((String) refund.get("failure_reason")).isNotBlank();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_logs WHERE action = 'PAYMENT_REFUNDED'"
                    + " AND target_type = 'PAYMENT' AND target_id = ?",
                Integer.class,
                ((Number) refund.get("id")).longValue()))
        .isEqualTo(1);
    // Thông báo huỷ đơn tới chủ lab; chưa có thông báo riêng về khoản hoàn chờ xử lý tay.
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            contains("đã bị huỷ"),
            contains("Photographer đã huỷ đơn"),
            any());
  }

  /** TC-SM08-08: IPN lỗi tới sau khi payment đã SUCCEEDED → bỏ qua (02), vẫn SUCCEEDED. */
  @Test
  @DisplayName("TC-SM08-08 IPN lỗi tới sau khi đã SUCCEEDED -> bỏ qua, payment vẫn SUCCEEDED")
  void tcSm0808_failureIpnAfterSucceeded_isIgnored() throws Exception {
    CreatedOrder order = createOnlineOrder(1);
    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "00", "00", "VNPSM0808"))
        .andExpect(jsonPath("$.RspCode").value("00"));

    mockMvc
        .perform(signedIpnGet(order.txnRef(), 110_000L, "99", "02", "VNPSM0808B"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("02"));

    assertThat(paymentStatusOf(order.orderId())).isEqualTo("SUCCEEDED");
    assertThat(paymentAuditCount(order.orderId(), "PAYMENT_FAILED")).isZero();
    assertThat(orderStatusOf(order.orderId())).isEqualTo("AWAITING_LAB_CONFIRMATION");
  }

  private String orderStatusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private int paymentAuditCount(long orderId, String action) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = ? AND target_type = 'PAYMENT'"
            + " AND target_id IN (SELECT id FROM payments WHERE service_order_id = ?)",
        Integer.class,
        action,
        orderId);
  }

  /** IPN có chữ ký bị sửa (hash của tham số khác). */
  private MockHttpServletRequestBuilder tamperedIpnGet(String txnRef, long amountVnd) {
    MockHttpServletRequestBuilder builder = get(PAYMENTS_PATH + "/vnpay/ipn");
    SortedMap<String, String> params = baseParams(txnRef, amountVnd, "00", "00", "VNPTAMPER");
    params.forEach(builder::param);
    builder.param("vnp_SecureHash", hmacSha512("tampered=" + txnRef));
    return builder;
  }

  private CreatedOrder createOnlineOrder(int rollCount) throws Exception {
    MvcResult res =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(onlineOrderJson(UUID.randomUUID(), rollCount)))
            .andExpect(status().isCreated())
            .andReturn();
    String body = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
    long id = ((Number) JsonPath.read(body, "$.id")).longValue();
    String txnRef = JsonPath.read(body, "$.payment.transactionCode");
    return new CreatedOrder(id, txnRef);
  }

  private MockHttpServletRequestBuilder signedIpnGet(
      String txnRef,
      long amountVnd,
      String responseCode,
      String transactionStatus,
      String gatewayTxnNo) {
    return applySignedParams(
        get(PAYMENTS_PATH + "/vnpay/ipn"),
        txnRef,
        amountVnd,
        responseCode,
        transactionStatus,
        gatewayTxnNo);
  }

  private MockHttpServletRequestBuilder signedReturnGet(
      String txnRef,
      long amountVnd,
      String responseCode,
      String transactionStatus,
      String gatewayTxnNo) {
    return applySignedParams(
        get(PAYMENTS_PATH + "/vnpay/return"),
        txnRef,
        amountVnd,
        responseCode,
        transactionStatus,
        gatewayTxnNo);
  }

  private MockHttpServletRequestBuilder applySignedParams(
      MockHttpServletRequestBuilder builder,
      String txnRef,
      long amountVnd,
      String responseCode,
      String transactionStatus,
      String gatewayTxnNo) {
    SortedMap<String, String> params =
        baseParams(txnRef, amountVnd, responseCode, transactionStatus, gatewayTxnNo);

    String queryToSign =
        params.entrySet().stream()
            .map(
                e ->
                    URLEncoder.encode(e.getKey(), StandardCharsets.US_ASCII)
                        + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII))
            .collect(Collectors.joining("&"));
    String hash = hmacSha512(queryToSign);

    params.forEach(builder::param);
    builder.param("vnp_SecureHash", hash);
    return builder;
  }

  private static SortedMap<String, String> baseParams(
      String txnRef,
      long amountVnd,
      String responseCode,
      String transactionStatus,
      String gatewayTxnNo) {
    SortedMap<String, String> params = new TreeMap<>();
    params.put("vnp_Amount", String.valueOf(amountVnd * 100L));
    params.put("vnp_BankCode", "NCB");
    params.put("vnp_Command", "pay");
    params.put("vnp_CurrCode", "VND");
    params.put("vnp_OrderInfo", "Thanh toan don hang FilmLink");
    params.put("vnp_PayDate", "20261128103000");
    params.put("vnp_ResponseCode", responseCode);
    params.put("vnp_TmnCode", "TESTTMN1");
    params.put("vnp_TransactionNo", gatewayTxnNo);
    params.put("vnp_TransactionStatus", transactionStatus);
    params.put("vnp_TxnRef", txnRef);
    params.put("vnp_Version", "2.1.0");
    return params;
  }

  private static String hmacSha512(String data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA512");
      mac.init(new SecretKeySpec(TEST_HMAC_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
      return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private String onlineOrderJson(UUID idempotencyKey, int rollCount) {
    List<String> rolls = new ArrayList<>();
    for (int i = 0; i < rollCount; i++) {
      rolls.add(
          """
          {"filmStockNameText":"Kodak Gold 200","filmFormatId":%d,"exposureCount":36,
           "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}
          """
              .formatted(format135Id, packageId, scanLId));
    }
    return """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"ONLINE",
         "specialRequest":"Scan ấm","rolls":[%s]}
        """
        .formatted(idempotencyKey, labId, String.join(",", rolls));
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private record CreatedOrder(long orderId, String txnRef) {}
}
