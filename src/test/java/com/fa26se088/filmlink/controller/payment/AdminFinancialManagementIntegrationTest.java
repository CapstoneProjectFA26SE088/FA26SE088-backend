package com.fa26se088.filmlink.controller.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.payment.ClosedOrderCommission;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.CommissionDebtService;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.LabSanctionService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration test toàn diện cho 6 nhóm Backend API quản trị dòng tiền của Admin (UC56 Dashboard,
 * Payout fail/retry/filter, Commission Debts & Sanctions, Payments Ledger & Manual Refunds,
 * Commissions & Rate Rules, System Parameter Categories & Extended Audit Logs, Admin Order Detail).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminFinancialManagementIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private PaymentRepository paymentRepository;
  @Autowired private CommissionService commissionService;
  @Autowired private CommissionDebtService commissionDebtService;
  @Autowired private LabSanctionService labSanctionService;
  @Autowired private PayoutService payoutService;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount admin;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab Admin Finance IT");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(
            labId, "C-41 135 Fin", "DEVELOPING", "C41", "135", 100_000L, "ON_SALE");
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      jdbcTemplate
          .queryForList(
              "SELECT receipt_blob_key FROM payouts WHERE film_lab_id = ? AND receipt_blob_key IS NOT NULL",
              String.class,
              id)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT receipt_blob_key FROM payments WHERE service_order_id IN ("
                  + orderIds
                  + ") AND receipt_blob_key IS NOT NULL",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT receipt_blob_key FROM payments WHERE commission_debt_id IN"
                  + " (SELECT id FROM commission_debts WHERE film_lab_id = ?)"
                  + " AND receipt_blob_key IS NOT NULL",
              String.class,
              id)
          .forEach(storageClient::delete);
      jdbcTemplate.update(
          "DELETE FROM payout_items WHERE payout_id IN (SELECT id FROM payouts WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM payouts WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM payout_accounts WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM lab_sanctions WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM commission_rate_rules WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "DELETE FROM commission_rate_rules WHERE service_package_id = ?", packageId);
      jdbcTemplate.update("DELETE FROM commissions WHERE film_lab_id = ?", id);
      jdbcTemplate.execute(
          "ALTER TABLE payment_gateway_events DISABLE TRIGGER payment_gateway_events_append_only");
      jdbcTemplate.execute(
          "ALTER TABLE commission_debt_reminders"
              + " DISABLE TRIGGER commission_debt_reminders_append_only");
      try {
        jdbcTemplate.update(
            "DELETE FROM payment_gateway_events WHERE payment_id IN"
                + " (SELECT id FROM payments WHERE service_order_id IN ("
                + orderIds
                + "))");
        jdbcTemplate.update(
            "DELETE FROM commission_debt_reminders WHERE commission_debt_id IN"
                + " (SELECT id FROM commission_debts WHERE film_lab_id = ?)",
            id);
      } finally {
        jdbcTemplate.execute(
            "ALTER TABLE commission_debt_reminders"
                + " ENABLE TRIGGER commission_debt_reminders_append_only");
        jdbcTemplate.execute(
            "ALTER TABLE payment_gateway_events ENABLE TRIGGER payment_gateway_events_append_only");
      }
      jdbcTemplate.update(
          "DELETE FROM payments WHERE commission_debt_id IN"
              + " (SELECT id FROM commission_debts WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM commission_debts WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-FIN-01 Admin payout filter, fail (PENDING -> FAILED) and retry (FAILED -> PENDING) flow")
  void tcFin01_payoutFilterFailAndRetry() throws Exception {
    long orderId = insertClosedOrder("ONLINE", 200_000L, Instant.now().minus(Duration.ofDays(10)));
    insertSucceededOrderPayment(orderId, 200_000L);
    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(
            orderId,
            labId,
            List.of(packageId),
            "ONLINE",
            200_000L,
            Instant.now().minus(Duration.ofDays(10))));

    // Configure lab payout account
    jdbcTemplate.update(
        "INSERT INTO payout_accounts (film_lab_id, bank_name, bank_account_number, account_holder_name)"
            + " VALUES (?, 'Vietcombank', '0123456789', 'LAB OWNER')",
        labId);

    assertThat(payoutService.generateDuePayouts()).isGreaterThanOrEqualTo(1);

    String listJson =
        mockMvc
            .perform(
                get("/api/v1/admin/payouts")
                    .param("recipientType", "FILM_LAB")
                    .param("filmLabId", String.valueOf(labId))
                    .param("status", "PENDING")
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].recipientDisplayName").value("Lab Admin Finance IT"))
            .andExpect(jsonPath("$.content[0].hasConfiguredPayoutAccount").value(true))
            .andExpect(jsonPath("$.content[0].items[0].grossAmountVnd").value(200_000))
            .andExpect(jsonPath("$.content[0].items[0].commissionVnd").value(20_000))
            .andExpect(jsonPath("$.content[0].items[0].amountVnd").value(180_000))
            .andReturn()
            .getResponse()
            .getContentAsString();

    Number payoutIdNum = JsonPath.read(listJson, "$.content[0].id");
    long payoutId = payoutIdNum.longValue();

    // Mark FAILED
    mockMvc
        .perform(
            post("/api/v1/admin/payouts/{id}/failed", payoutId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"failureReason\":\"Sai tên chủ tài khoản ngân hàng\"}")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.failureReason").value("Sai tên chủ tài khoản ngân hàng"));

    // Retry FAILED -> PENDING
    mockMvc
        .perform(
            post("/api/v1/admin/payouts/{id}/retry", payoutId)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.failureReason").doesNotExist());
  }

  @Test
  @DisplayName(
      "TC-FIN-02 Admin payments search (AWAITING_MANUAL), manual refund receipt upload and gateway events")
  void tcFin02_adminPaymentsAndManualRefund() throws Exception {
    long orderId = insertClosedOrder("ONLINE", 150_000L, Instant.now().minus(Duration.ofDays(1)));
    Payment origin = insertSucceededOrderPayment(orderId, 150_000L);

    Payment refund = new Payment();
    refund.setTransactionCode("RF" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
    refund.setPurpose(PaymentPurpose.ORDER_REFUND);
    refund.setDirection(PaymentDirection.OUT);
    refund.setMethod(PaymentMethod.VNPAY);
    refund.setStatus(PaymentStatus.AWAITING_MANUAL);
    refund.setAmountVnd(50_000L);
    refund.setServiceOrderId(orderId);
    refund.setCounterpartyAccountId(photographer.getId());
    refund.setRefundedPaymentId(origin.getId());
    refund.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    refund.setFailureReason("Cổng thanh toán từ chối hoàn tự động");
    Payment savedRefund = paymentRepository.save(refund);

    // Search AWAITING_MANUAL queue
    mockMvc
        .perform(
            get("/api/v1/admin/payments")
                .param("status", "AWAITING_MANUAL")
                .param("serviceOrderId", String.valueOf(orderId))
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(savedRefund.getId()))
        .andExpect(jsonPath("$.content[0].counterpartyEmail").value(photographer.getEmail()));

    // Complete manual refund with receipt
    MockMultipartFile receipt =
        new MockMultipartFile("receipt", "refund-receipt.png", "image/png", tinyPng());
    mockMvc
        .perform(
            multipart("/api/v1/admin/payments/{id}/manual-refund", savedRefund.getId())
                .file(receipt)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCEEDED"))
        .andExpect(jsonPath("$.method").value("BANK_TRANSFER"))
        .andExpect(jsonPath("$.receiptUrl", notNullValue()));

    // Gateway events endpoint returns 200 list
    mockMvc
        .perform(
            get("/api/v1/admin/payments/{id}/gateway-events", origin.getId())
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk());

    // Admin cross-link order detail returns 200 (no longer blocked with 403)
    mockMvc
        .perform(
            get("/api/v1/admin/orders/{id}", orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(orderId));
  }

  @Test
  @DisplayName("TC-FIN-03 Admin CommissionRateRule CRUD (0-30%) and global commissions ledger")
  void tcFin03_commissionRateRuleCrudAndGlobalLedger() throws Exception {
    // Create lab rule 8.50%
    String createdJson =
        mockMvc
            .perform(
                post("/api/v1/admin/commission-rate-rules")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"filmLabId\":"
                            + labId
                            + ",\"ratePercent\":8.50,\"note\":\"Ưu đãi đối tác\"}")
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.targetType").value("LAB"))
            .andExpect(jsonPath("$.labName").value("Lab Admin Finance IT"))
            .andExpect(jsonPath("$.ratePercent").value(8.5))
            .andReturn()
            .getResponse()
            .getContentAsString();

    long ruleId = ((Number) JsonPath.read(createdJson, "$.id")).longValue();

    // Duplicate lab rule -> 409
    mockMvc
        .perform(
            post("/api/v1/admin/commission-rate-rules")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"filmLabId\":" + labId + ",\"ratePercent\":7.00}")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("COMMISSION_RATE_RULE_ALREADY_EXISTS"));

    // Update rule to 7.25%
    mockMvc
        .perform(
            put("/api/v1/admin/commission-rate-rules/{id}", ruleId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ratePercent\":7.25,\"note\":\"Cập nhật quý 4\"}")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ratePercent").value(7.25));

    // List rules
    mockMvc
        .perform(
            get("/api/v1/admin/commission-rate-rules")
                .param("targetType", "LAB")
                .param("filmLabId", String.valueOf(labId))
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));

    // Delete rule -> 204
    mockMvc
        .perform(
            delete("/api/v1/admin/commission-rate-rules/{id}", ruleId)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isNoContent());
  }

  @Test
  @DisplayName(
      "TC-FIN-04 Admin commission debt queue, multipart receipt report, manual reminder and sanction auto-lift")
  void tcFin04_debtQueueMultipartReportAndSanctionLift() throws Exception {
    ZoneId vn = ZoneId.of("Asia/Ho_Chi_Minh");
    LocalDate billingPeriod = LocalDate.now(vn).minusMonths(2).withDayOfMonth(1);
    Instant closedAt = billingPeriod.plusDays(14).atTime(10, 0).atZone(vn).toInstant();
    long orderId = insertClosedOrder("PAY_AT_LAB", 300_000L, closedAt);
    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(
            orderId, labId, List.of(packageId), "PAY_AT_LAB", 300_000L, closedAt));

    CommissionDebtResponse debt =
        commissionDebtService.generateMonthlyDebt(labId, billingPeriod);
    assertThat(debt).isNotNull();

    // Evaluate overdue sanctions (due date 2026-11-10 is in the past relative to 2026-12-18)
    labSanctionService.evaluateOverdueSanctions();

    // Admin sees active sanction
    mockMvc
        .perform(
            get("/api/v1/admin/lab-sanctions")
                .param("filmLabId", String.valueOf(labId))
                .param("activeOnly", "true")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));

    // Submit multipart debt payment report
    MockMultipartFile debtReceipt =
        new MockMultipartFile("receipt", "debt-transfer.png", "image/png", tinyPng());
    mockMvc
        .perform(
            multipart("/api/v1/commission-debts/{id}/payment-reports", debt.id())
                .file(debtReceipt)
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());

    // Record manual reminder
    mockMvc
        .perform(
            post("/api/v1/admin/commission-debts/{id}/reminders", debt.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contactOutcome\":\"Đã gọi điện chủ Lab, cam kết nộp trong ngày\"}")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reminderType").value("MANUAL"));

    // Admin inspects full dossier (commissions + signed receiptUrl + reminders + activeSanction)
    mockMvc
        .perform(
            get("/api/v1/admin/commission-debts/{id}", debt.id())
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.labName").value("Lab Admin Finance IT"))
        .andExpect(jsonPath("$.commissions[0].amountVnd").value(30_000))
        .andExpect(jsonPath("$.paymentReports[0].receiptUrl", notNullValue()))
        .andExpect(jsonPath("$.reminders[0].reminderType").value("MANUAL"))
        .andExpect(jsonPath("$.activeSanction.sanctionLevel", greaterThanOrEqualTo(1)));

    // Confirm debt -> automatically lifts active sanction
    mockMvc
        .perform(
            post("/api/v1/commission-debts/{id}/confirmation", debt.id())
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));

    mockMvc
        .perform(
            get("/api/v1/admin/lab-sanctions")
                .param("filmLabId", String.valueOf(labId))
                .param("activeOnly", "true")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  @DisplayName(
      "TC-FIN-05 UC56 Financial Dashboard endpoints, SystemParameter category and AuditLog filters")
  void tcFin05_dashboardSystemParamsAndAuditFilters() throws Exception {
    // UC56 Dashboard endpoints
    mockMvc
        .perform(
            get("/api/v1/admin/dashboard/finance/summary")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.netRealizedProfitVnd").isNumber())
        .andExpect(jsonPath("$.escrowCashBalanceVnd").isNumber());

    mockMvc
        .perform(
            get("/api/v1/admin/dashboard/finance/trends")
                .param("granularity", "MONTH")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/dashboard/finance/top-labs")
                .param("limit", "5")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/dashboard/finance/alerts")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.awaitingManualRefundCount").isNumber())
        .andExpect(jsonPath("$.sanctionedLabCount").isNumber());

    // System parameters include category
    mockMvc
        .perform(
            get("/api/v1/admin/system-parameters")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].category", hasItem("COMMISSION_AND_BILLING")));

    // Extended Audit Log search with multiple targetTypes
    mockMvc
        .perform(
            get("/api/v1/admin/audit-logs")
                .param("targetTypes", "PAYMENT,COMMISSION,PAYOUT")
                .param("outcome", "SUCCESS")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray());

    // Non-admin blocked with 403
    mockMvc
        .perform(
            get("/api/v1/admin/dashboard/finance/summary")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
  }

  private long insertClosedOrder(String paymentMethod, long totalVnd, Instant closedAt) {
    String code = "ORD-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    Timestamp ts = Timestamp.from(closedAt);
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders (
          order_code, idempotency_key, photographer_account_id, film_lab_id,
          service_tier, payment_method, film_handover_method, status,
          estimated_total_vnd, final_total_vnd, price_locked_at,
          expected_return_at, promised_return_at, machine_assignment_confirmed_at,
          accepted_at, delivered_at, closed_at
        ) VALUES (?, ?, ?, ?, 'STANDARD', ?, 'SELF_DROP_OFF', 'CLOSED', ?, ?, ?, ?, ?, ?, ?, ?, ?)
        RETURNING id
        """,
        Long.class,
        code,
        UUID.randomUUID(),
        photographer.getId(),
        labId,
        paymentMethod,
        totalVnd,
        totalVnd,
        ts,
        ts,
        ts,
        ts,
        ts,
        ts,
        ts);
  }

  private Payment insertSucceededOrderPayment(long orderId, long amountVnd) {
    Payment p = new Payment();
    p.setTransactionCode("PAY" + UUID.randomUUID().toString().replace("-", "").substring(0, 9));
    p.setPurpose(PaymentPurpose.ORDER_PAYMENT);
    p.setDirection(PaymentDirection.IN);
    p.setMethod(PaymentMethod.VNPAY);
    p.setStatus(PaymentStatus.SUCCEEDED);
    p.setAmountVnd(amountVnd);
    p.setServiceOrderId(orderId);
    p.setCounterpartyAccountId(photographer.getId());
    p.setPaymentUrlExpiresAt(Instant.now().plus(Duration.ofMinutes(15)));
    p.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    p.setSucceededAt(Instant.now());
    return paymentRepository.save(p);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private static byte[] tinyPng() throws IOException {
    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "png", out);
    return out.toByteArray();
  }
}
