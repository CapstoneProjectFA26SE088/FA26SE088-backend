package com.fa26se088.filmlink.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.payment.VnPayClient;
import com.fa26se088.filmlink.client.payment.VnPayQueryDrResponse;
import com.fa26se088.filmlink.dto.payment.response.VnPayIpnResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P13 · UH-19, BE2-14 VNPay QueryDR Reconciliation Job (mocked VnPayClient). */
@SpringBootTest
@ActiveProfiles("test")
class PaymentReconciliationIntegrationTest {

  @Autowired private PaymentReconciliationJob job;
  @Autowired private PaymentService paymentService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  @MockitoBean private VnPayClient vnPayClient;

  private Long userId;
  private Long labOwnerId;
  private Long appId;
  private Long labId;
  private Long orderId;
  private Long paymentId;
  private String txnCode;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    UserAccount account = new UserAccount();
    account.setEmail("p13-user-" + tag + "@test.com");
    account.setPasswordHash("hashed");
    account.setFullName("User P13");
    account.setRole(UserAccountRole.PHOTOGRAPHER);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(Instant.now());
    account.setTermsAcceptedAt(Instant.now());
    userId = userAccountRepository.save(account).getId();

    UserAccount labOwner = new UserAccount();
    labOwner.setEmail("p13-lab-" + tag + "@test.com");
    labOwner.setPasswordHash("hashed");
    labOwner.setFullName("Lab P13");
    labOwner.setRole(UserAccountRole.FILM_LAB_OWNER);
    labOwner.setStatus(UserAccountStatus.ACTIVE);
    labOwner.setEmailVerifiedAt(Instant.now());
    labOwner.setTermsAcceptedAt(Instant.now());
    labOwnerId = userAccountRepository.save(labOwner).getId();

    appId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications (
              application_code, lab_name, tax_code, address_line, district, province,
              contact_email, contact_phone, status, reviewed_at
            ) VALUES (?, ?, ?, '123 Le Loi', 'Quan 1', 'TP Ho Chi Minh', 'lab@test.com', '0901234567', 'APPROVED', now())
            RETURNING id
            """,
            Long.class,
            "AP13-" + tag,
            "Lab P13 " + tag,
            String.valueOf(
                java.util.concurrent.ThreadLocalRandom.current()
                    .nextLong(1_000_000_000L, 9_999_999_999L)));

    labId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO film_labs (
              owner_account_id, lab_registration_application_id, lab_name, address_line, district, province,
              contact_email, contact_phone, is_accepting_orders
            ) VALUES (?, ?, ?, '123 Le Loi', 'Quan 1', 'TP Ho Chi Minh', 'lab@test.com', '0901234567', true)
            RETURNING id
            """,
            Long.class,
            labOwnerId,
            appId,
            "Lab P13 " + tag);

    orderId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders (
              order_code, idempotency_key, photographer_account_id, film_lab_id,
              service_tier, film_handover_method, payment_method, status,
              estimated_total_vnd, expected_return_at, version
            ) VALUES (?, ?, ?, ?, 'STANDARD', 'SELF_DROP_OFF', 'ONLINE', 'AWAITING_PAYMENT',
              150000, ?, 0)
            RETURNING id
            """,
            Long.class,
            "ORD-P13-" + tag,
            UUID.randomUUID(),
            userId,
            labId,
            Timestamp.from(Instant.now().plus(3, ChronoUnit.DAYS)));

    txnCode = "P13TXN" + tag.toUpperCase();
    Instant created = Instant.now().minus(30, ChronoUnit.MINUTES);
    paymentId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO payments (
              transaction_code, service_order_id, counterparty_account_id,
              purpose, direction, method, amount_vnd, status,
              payment_url_expires_at, created_at
            ) VALUES (?, ?, ?, 'ORDER_PAYMENT', 'IN', 'VNPAY', 150000, 'PENDING', ?, ?)
            RETURNING id
            """,
            Long.class,
            txnCode,
            orderId,
            userId,
            Timestamp.from(created.plus(15, ChronoUnit.MINUTES)),
            Timestamp.from(created));

    when(vnPayClient.isQueryConfigured()).thenReturn(true);
  }

  @AfterEach
  void tearDown() {
    transactionTemplate.executeWithoutResult(
        status -> {
          jdbcTemplate.update(
              "UPDATE payments SET status = 'EXPIRED' WHERE id = ? AND status = 'PENDING'",
              paymentId);
        });
  }

  @Test
  @DisplayName("P13-01 QueryDR 00/00 finalizes PENDING -> SUCCEEDED and subsequent IPN is idempotent no-op")
  void queryDrSuccessAndSubsequentIpnIdempotent() {
    when(vnPayClient.queryTransaction(eq(txnCode), any(), anyString(), anyString()))
        .thenReturn(
            new VnPayQueryDrResponse(
                true,
                "00",
                "00",
                "VNP123456",
                150_000L,
                "NCB",
                "{\"vnp_ResponseCode\":\"00\",\"vnp_SecureHash\":\"<REDACTED>\"}"));

    job.run();

    String status =
        jdbcTemplate.queryForObject(
            "SELECT status FROM payments WHERE id = ?", String.class, paymentId);
    String rawPayload =
        jdbcTemplate.queryForObject(
            "SELECT raw_payload FROM payment_gateway_events WHERE payment_id = ? AND event_type = 'QUERY'",
            String.class,
            paymentId);
    assertThat(status).isEqualTo("SUCCEEDED");
    assertThat(rawPayload).contains("<REDACTED>");

    // Subsequent IPN sees already confirmed
    when(vnPayClient.verifySignature(any())).thenReturn(true);
    VnPayIpnResponse ipnRes =
        paymentService.processVnPayIpn(
            Map.of(
                "vnp_TxnRef", txnCode,
                "vnp_Amount", "15000000",
                "vnp_ResponseCode", "00",
                "vnp_TransactionStatus", "00",
                "vnp_TransactionNo", "VNP123456",
                "vnp_SecureHash", "dummy"));
    assertThat(ipnRes.rspCode()).isEqualTo("02");
  }

  @Test
  @DisplayName("P13-02 Invalid QueryDR signature is recorded with is_signature_valid=false and ignored")
  void invalidSignatureLoggedAndIgnored() {
    when(vnPayClient.queryTransaction(eq(txnCode), any(), anyString(), anyString()))
        .thenReturn(
            new VnPayQueryDrResponse(
                false,
                "00",
                "00",
                "VNP999999",
                150_000L,
                "NCB",
                "{\"vnp_ResponseCode\":\"00\",\"vnp_SecureHash\":\"<REDACTED>\"}"));

    job.run();

    String status =
        jdbcTemplate.queryForObject(
            "SELECT status FROM payments WHERE id = ?", String.class, paymentId);
    Boolean sigValid =
        jdbcTemplate.queryForObject(
            "SELECT is_signature_valid FROM payment_gateway_events WHERE payment_id = ? AND event_type = 'QUERY'",
            Boolean.class,
            paymentId);
    assertThat(status).isEqualTo("PENDING");
    assertThat(sigValid).isFalse();
  }

  @Test
  @DisplayName("P13-03 Payment older than 24h window is skipped by reconciliation job")
  void paymentOlderThan24HoursSkipped() {
    jdbcTemplate.update(
        "UPDATE payments SET created_at = ? WHERE id = ?",
        Timestamp.from(Instant.now().minus(25, ChronoUnit.HOURS)),
        paymentId);

    job.run();

    verify(vnPayClient, never()).queryTransaction(eq(txnCode), any(), anyString(), anyString());
    String status =
        jdbcTemplate.queryForObject(
            "SELECT status FROM payments WHERE id = ?", String.class, paymentId);
    assertThat(status).isEqualTo("PENDING");
  }
}
