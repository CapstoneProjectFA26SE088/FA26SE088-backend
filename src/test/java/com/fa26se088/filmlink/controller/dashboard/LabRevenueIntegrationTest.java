package com.fa26se088.filmlink.controller.dashboard;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.payment.ClosedOrderCommission;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.CommissionService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration test cho P09 (UC15, SCR-46, BR-10, BR-20): báo cáo doanh thu Film Lab. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabRevenueIntegrationTest {

  private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private CommissionService commissionService;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount otherOwner;
  private UserAccount photographer;
  private long labId;
  private long otherLabId;
  private long packageId;
  private long serviceTypeId;
  private long filmFormatId;
  private long filmProcessId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab P09 Revenue");
    otherLabId = fixture.createLab(otherOwner, "Lab P09 Other");
    labIds.add(labId);
    labIds.add(otherLabId);
    packageId =
        fixture.insertPackage(
            labId, "C-41 135 P09", "DEVELOPING", "C41", "135", 100_000L, "ON_SALE");
    serviceTypeId =
        jdbcTemplate.queryForObject(
            "SELECT service_type_id FROM service_packages WHERE id = ?", Long.class, packageId);
    filmFormatId =
        jdbcTemplate.queryForObject(
            "SELECT film_format_id FROM service_packages WHERE id = ?", Long.class, packageId);
    filmProcessId =
        jdbcTemplate.queryForObject(
            "SELECT film_process_id FROM service_packages WHERE id = ?", Long.class, packageId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      jdbcTemplate.update(
          "DELETE FROM payout_items WHERE payout_id IN (SELECT id FROM payouts WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM payouts WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM commissions WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM commission_debts WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "DELETE FROM film_rolls WHERE service_order_id IN (SELECT id FROM service_orders WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "P09-01 Mixed ONLINE + PAY_AT_LAB revenue reconciliation, zero-filled series, multi-roll orders distinct, isolation & validation")
  void p0901_revenueReportOrdersIsolationAndValidation() throws Exception {
    LocalDate from = LocalDate.of(2026, 12, 1);
    LocalDate to = LocalDate.of(2026, 12, 3);
    Instant dec1 = LocalDate.of(2026, 12, 1).atTime(10, 0).atZone(VN).toInstant();
    Instant dec3 = LocalDate.of(2026, 12, 3).atTime(15, 0).atZone(VN).toInstant();

    // Order 1: ONLINE, 2 rolls of same package (200k), 10% commission = 20k
    long onlineOrderId = insertClosedOrder(labId, "ONLINE", 200_000L, dec1);
    insertRoll(onlineOrderId, 1, 100_000L);
    insertRoll(onlineOrderId, 2, 100_000L);
    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(
            onlineOrderId, labId, List.of(packageId), "ONLINE", 200_000L, dec1));

    // Order 2: PAY_AT_LAB, 1 roll (100k), 10% commission = 10k
    long payAtLabOrderId = insertClosedOrder(labId, "PAY_AT_LAB", 100_000L, dec3);
    insertRoll(payAtLabOrderId, 1, 100_000L);
    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(
            payAtLabOrderId, labId, List.of(packageId), "PAY_AT_LAB", 100_000L, dec3));

    // Cancelled order with 60k fee on Dec 2
    insertCancelledOrder(labId, 60_000L, LocalDate.of(2026, 12, 2).atTime(12, 0).atZone(VN).toInstant());

    // Paid payout in range: 180k
    insertPaidPayout(labId, 180_000L, dec3);

    // Unpaid overdue debt: 350k
    insertOverdueDebt(labId, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 10), 350_000L);

    // 1. Lab owner gets accurate totals, breakdowns, 3 zero-filled DAY buckets, and overdue debt
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue")
                .param("from", from.toString())
                .param("to", to.toString())
                .param("granularity", "DAY")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totals.closedOrders").value(2))
        .andExpect(jsonPath("$.totals.serviceValueVnd").value(300_000))
        .andExpect(jsonPath("$.totals.commissionVnd").value(30_000))
        .andExpect(jsonPath("$.totals.netRevenueVnd").value(270_000))
        .andExpect(jsonPath("$.totals.cancellationFeeVnd").value(60_000))
        .andExpect(jsonPath("$.totals.payoutsReceivedVnd").value(180_000))
        .andExpect(jsonPath("$.totals.outstandingDebtVnd").value(350_000))
        .andExpect(jsonPath("$.byPaymentMethod.length()").value(2))
        .andExpect(jsonPath("$.byServiceType[0].closedOrders").value(2))
        .andExpect(jsonPath("$.byServiceType[0].serviceValueVnd").value(300_000))
        .andExpect(jsonPath("$.series.length()").value(3))
        .andExpect(jsonPath("$.series[1].periodStart").value("2026-12-02"))
        .andExpect(jsonPath("$.series[1].closedOrders").value(0))
        .andExpect(jsonPath("$.debtByBillingPeriod[0].period").value("2026-10"))
        .andExpect(jsonPath("$.debtByBillingPeriod[0].status").value("OVERDUE"));

    // 2. Multi-roll order filtered by serviceTypeId returns 1 distinct row per order (2 total, not 3)
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue/orders")
                .param("from", from.toString())
                .param("to", to.toString())
                .param("serviceTypeId", String.valueOf(serviceTypeId))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].orderId", hasItem((int) onlineOrderId)));

    // 3. Other lab sees all zeros (isolation)
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue")
                .param("from", from.toString())
                .param("to", to.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(otherOwner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totals.closedOrders").value(0))
        .andExpect(jsonPath("$.totals.serviceValueVnd").value(0))
        .andExpect(jsonPath("$.totals.outstandingDebtVnd").value(0));

    // 4. Empty period returns 200 with all zeros
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue")
                .param("from", "2025-01-01")
                .param("to", "2025-01-02")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totals.closedOrders").value(0))
        .andExpect(jsonPath("$.series.length()").value(2));

    // 5. > 12 months -> 400
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue")
                .param("from", "2025-01-01")
                .param("to", "2026-01-02")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

    // 6. from > to -> 400
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/revenue")
                .param("from", "2026-12-10")
                .param("to", "2026-12-01")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  private long insertClosedOrder(
      long targetLabId, String paymentMethod, long totalVnd, Instant closedAt) {
    String code = "ORDP09" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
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
        targetLabId,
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

  private void insertRoll(long orderId, int sequence, long unitPriceVnd) {
    jdbcTemplate.update(
        """
        INSERT INTO film_rolls (
          service_order_id, roll_sequence, film_stock_name_text, film_format_id,
          film_process_id, service_package_id, exposure_count, unit_price_vnd, status
        ) VALUES (?, ?, 'Kodak Gold 200', ?, ?, ?, 36, ?, 'RECEIVED')
        """,
        orderId,
        sequence,
        filmFormatId,
        filmProcessId,
        packageId,
        unitPriceVnd);
  }

  private void insertCancelledOrder(long targetLabId, long feeVnd, Instant cancelledAt) {
    String code = "CANP09" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    Timestamp ts = Timestamp.from(cancelledAt);
    jdbcTemplate.update(
        """
        INSERT INTO service_orders (
          order_code, idempotency_key, photographer_account_id, film_lab_id,
          service_tier, payment_method, film_handover_method, status,
          estimated_total_vnd, expected_return_at,
          cancelled_at, cancelled_by_account_id, cancellation_reason, cancellation_fee_vnd
        ) VALUES (?, ?, ?, ?, 'STANDARD', 'ONLINE', 'SELF_DROP_OFF', 'CANCELLED', 300000, ?, ?, ?, 'Huỷ đơn test P09', ?)
        """,
        code,
        UUID.randomUUID(),
        photographer.getId(),
        targetLabId,
        ts,
        ts,
        photographer.getId(),
        feeVnd);
  }

  private void insertPaidPayout(long targetLabId, long amountVnd, Instant paidAt) {
    String code = "POP09" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    jdbcTemplate.update(
        """
        INSERT INTO payouts (
          payout_code, recipient_type, film_lab_id, amount_vnd, status,
          bank_name, bank_account_number, account_holder_name,
          receipt_blob_key, executed_by_account_id, paid_at
        ) VALUES (?, 'FILM_LAB', ?, ?, 'PAID', 'Vietcombank', '0123456789', 'LAB P09', 'payout-receipt/p09.png', ?, ?)
        """,
        code,
        targetLabId,
        amountVnd,
        owner.getId(),
        Timestamp.from(paidAt));
  }

  private void insertOverdueDebt(
      long targetLabId, LocalDate billingPeriod, LocalDate dueDate, long amountVnd) {
    jdbcTemplate.update(
        """
        INSERT INTO commission_debts (
          film_lab_id, billing_period, due_date, total_amount_vnd, paid_amount_vnd, status
        ) VALUES (?, ?, ?, ?, 0, 'UNPAID')
        """,
        targetLabId,
        Date.valueOf(billingPeriod),
        Date.valueOf(dueDate),
        amountVnd);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
