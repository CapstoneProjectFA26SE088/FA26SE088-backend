package com.fa26se088.filmlink.controller.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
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
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/** Integration test cho P08 (BE2-03, KG-23, HD-04): phí huỷ 20% đơn ONLINE vào payout của Lab. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CancellationFeePayoutIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private PaymentRepository paymentRepository;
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
    labId = fixture.createLab(owner, "Lab P08 Cancellation Fee");
    labIds.add(labId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      jdbcTemplate.update(
          "DELETE FROM complaints WHERE service_order_id IN (SELECT id FROM service_orders WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update(
          "DELETE FROM payout_items WHERE payout_id IN (SELECT id FROM payouts WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM payouts WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "DELETE FROM payments WHERE service_order_id IN (SELECT id FROM service_orders WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "P08-01 ONLINE cancelled with 40k fee (10% commission -> 36k payout), idempotent rerun, lab payout & admin summary")
  void p0801_onlineCancelledAfterReceipt_generatesPayoutItemAndReconciles() throws Exception {
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    long eligibleOrderId = insertCancelledOrder("ONLINE", 200_000L, 40_000L, now);
    long p1 = insertSucceededPayment(eligibleOrderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, 200_000L, now, null);
    insertSucceededPayment(eligibleOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 160_000L, now, p1);

    // Cancelled before receipt (fee = 0) -> skipped
    long zeroFeeOrderId = insertCancelledOrder("ONLINE", 100_000L, 0L, now);
    long p2 = insertSucceededPayment(zeroFeeOrderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, 100_000L, now, null);
    insertSucceededPayment(zeroFeeOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 100_000L, now, p2);

    // PAY_AT_LAB cancelled with fee -> skipped (Known Gap)
    insertCancelledOrder("PAY_AT_LAB", 200_000L, 40_000L, now);

    // ONLINE cancelled with open complaint -> skipped
    long complaintOrderId = insertCancelledOrder("ONLINE", 200_000L, 40_000L, now);
    long p3 = insertSucceededPayment(complaintOrderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, 200_000L, now, null);
    insertSucceededPayment(complaintOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 160_000L, now, p3);
    insertOpenComplaint(complaintOrderId);

    // ONLINE cancelled with partial post-cancel complaint refund -> netRetained = 30k, 10% -> 27k
    long partialRefundOrderId = insertCancelledOrder("ONLINE", 200_000L, 40_000L, now);
    long p4 = insertSucceededPayment(partialRefundOrderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, 200_000L, now, null);
    insertSucceededPayment(partialRefundOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 160_000L, now, p4);
    insertSucceededPayment(partialRefundOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 10_000L, now, p4);

    // ONLINE cancelled with full refund (netRetained = 0) -> skipped
    long fullRefundOrderId = insertCancelledOrder("ONLINE", 200_000L, 40_000L, now);
    long p5 = insertSucceededPayment(fullRefundOrderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, 200_000L, now, null);
    insertSucceededPayment(fullRefundOrderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, 200_000L, now, p5);

    String beforeBody =
        mockMvc
            .perform(
                get("/api/v1/admin/dashboard/finance/summary")
                    .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                    .param("to", now.plus(1, ChronoUnit.HOURS).toString())
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long beforeFeePayout =
        ((Number) JsonPath.read(beforeBody, "$.cancellationFeePayoutVnd")).longValue();

    int created = payoutService.generateDuePayouts();
    assertThat(created).isGreaterThanOrEqualTo(1);

    // Second run must be idempotent for our lab
    int secondRun = payoutService.generateDuePayouts();
    assertThat(secondRun).isZero();

    mockMvc
        .perform(
            get("/api/v1/film-labs/me/payouts")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].amountVnd").value(63_000))
        .andExpect(jsonPath("$.content[0].items.length()").value(2))
        .andExpect(jsonPath("$.content[0].items[*].itemType", hasItem("CANCELLATION_FEE")))
        .andExpect(jsonPath("$.content[0].items[*].amountVnd", hasItem(36_000)))
        .andExpect(jsonPath("$.content[0].items[*].amountVnd", hasItem(27_000)));

    String afterBody =
        mockMvc
            .perform(
                get("/api/v1/admin/dashboard/finance/summary")
                    .param("from", now.minus(1, ChronoUnit.HOURS).toString())
                    .param("to", now.plus(1, ChronoUnit.HOURS).toString())
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long afterFeePayout =
        ((Number) JsonPath.read(afterBody, "$.cancellationFeePayoutVnd")).longValue();
    assertThat(afterFeePayout - beforeFeePayout).isEqualTo(63_000L);
  }

  private long insertCancelledOrder(
      String paymentMethod, long totalVnd, long cancellationFeeVnd, Instant cancelledAt) {
    String code = "ORDP08" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    Timestamp ts = Timestamp.from(cancelledAt);
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders (
          order_code, idempotency_key, photographer_account_id, film_lab_id,
          service_tier, payment_method, film_handover_method, status,
          estimated_total_vnd, expected_return_at,
          cancelled_at, cancelled_by_account_id, cancellation_reason, cancellation_fee_vnd
        ) VALUES (?, ?, ?, ?, 'STANDARD', ?, 'SELF_DROP_OFF', 'CANCELLED', ?, ?, ?, ?, 'Khách huỷ đơn kiểm thử P08', ?)
        RETURNING id
        """,
        Long.class,
        code,
        UUID.randomUUID(),
        photographer.getId(),
        labId,
        paymentMethod,
        totalVnd,
        ts,
        ts,
        photographer.getId(),
        cancellationFeeVnd);
  }

  private long insertSucceededPayment(
      long orderId,
      PaymentPurpose purpose,
      PaymentDirection direction,
      long amountVnd,
      Instant at,
      Long refundedPaymentId) {
    Payment p = new Payment();
    p.setTransactionCode("TXP08" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
    p.setPurpose(purpose);
    p.setDirection(direction);
    p.setMethod(PaymentMethod.VNPAY);
    p.setStatus(PaymentStatus.SUCCEEDED);
    p.setAmountVnd(amountVnd);
    p.setServiceOrderId(orderId);
    p.setCounterpartyAccountId(photographer.getId());
    p.setRefundedPaymentId(refundedPaymentId);
    p.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    if (direction == PaymentDirection.IN) {
      p.setPaymentUrlExpiresAt(at.plusSeconds(900));
    }
    p.setSucceededAt(at);
    return paymentRepository.saveAndFlush(p).getId();
  }

  private void insertOpenComplaint(long orderId) {
    String code = "CMPP08" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    jdbcTemplate.update(
        """
        INSERT INTO complaints (
          complaint_code, service_order_id, raised_by_account_id, complaint_type,
          description, status
        ) VALUES (?, ?, ?, 'PAYMENT_DISPUTE', 'Khiếu nại phí huỷ đang mở để kiểm thử P08 chặn payout.', 'OPEN')
        """,
        code,
        orderId,
        photographer.getId());
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
