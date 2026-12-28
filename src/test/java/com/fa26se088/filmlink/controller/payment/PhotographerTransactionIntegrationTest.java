package com.fa26se088.filmlink.controller.payment;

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

/** Integration test cho P07 (BE2-01, HD-04): lịch sử giao dịch và tổng hợp của Photographer. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhotographerTransactionIntegrationTest {

  private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private PaymentRepository paymentRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private UserAccount otherPhotographer;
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
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    otherPhotographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab P07 Transactions");
    labIds.add(labId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      jdbcTemplate.update(
          "DELETE FROM payments WHERE consignment_sale_id IN (SELECT id FROM consignment_sales WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update(
          "DELETE FROM market_price_observations WHERE consignment_sale_id IN (SELECT id FROM consignment_sales WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM consignment_sales WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM consignment_listings WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "DELETE FROM consignment_items WHERE consignment_booking_id IN (SELECT id FROM consignment_bookings WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update("DELETE FROM consignment_bookings WHERE film_lab_id = ?", id);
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
      "P07-01 Full flow (pay, cancel fee, refund, consignment buy, failed excluded from summary), isolation, and validation")
  void p0701_fullFlowSummaryIsolationAndValidation() throws Exception {
    LocalDate today = LocalDate.now(VN);
    Instant at = today.atTime(10, 0).atZone(VN).toInstant();

    // Cancelled order: paid 200k, fee 40k, refunded 160k
    long orderId = insertCancelledOrder(photographer.getId(), 200_000L, 40_000L, at);
    long payId =
        insertOrderPayment(
            orderId, PaymentPurpose.ORDER_PAYMENT, PaymentDirection.IN, PaymentStatus.SUCCEEDED, 200_000L, at, null);
    insertOrderPayment(
        orderId, PaymentPurpose.ORDER_REFUND, PaymentDirection.OUT, PaymentStatus.SUCCEEDED, 160_000L, at.plusSeconds(60), payId);
    // Failed payment must be excluded from summary
    insertOrderPayment(
        orderId, PaymentPurpose.ORDER_TOP_UP, PaymentDirection.IN, PaymentStatus.FAILED, 50_000L, at.plusSeconds(120), null);

    // Consignment sale purchase: 1,500,000 VND
    long saleId = insertConsignmentSale(photographer.getId(), 1_500_000L, at.plusSeconds(180));
    insertSalePayment(saleId, PaymentPurpose.SALE_PAYMENT, PaymentDirection.IN, PaymentStatus.SUCCEEDED, 1_500_000L, at.plusSeconds(180));

    // 1. Photographer sees all 5 items (including FAILED top-up, fee, refund, sale payment)
    mockMvc
        .perform(
            get("/api/v1/me/transactions")
                .param("from", today.toString())
                .param("to", today.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(5))
        .andExpect(jsonPath("$.content[*].type", hasItem("ORDER_PAYMENT")))
        .andExpect(jsonPath("$.content[*].type", hasItem("CANCELLATION_FEE")))
        .andExpect(jsonPath("$.content[*].type", hasItem("ORDER_REFUND")))
        .andExpect(jsonPath("$.content[*].type", hasItem("SALE_PAYMENT")))
        .andExpect(jsonPath("$.content[?(@.type == 'ORDER_REFUND')].direction", hasItem("IN")))
        .andExpect(jsonPath("$.content[?(@.type == 'CANCELLATION_FEE')].direction", hasItem("OUT")));

    // 2. Summary excludes FAILED and does not double-count cancellation fees
    // totalPaid = 200k + 1,500k = 1,700k; totalRefunded = 160k; totalCancellationFees = 40k
    mockMvc
        .perform(
            get("/api/v1/me/transactions/summary")
                .param("from", today.toString())
                .param("to", today.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalPaidVnd").value(1_700_000))
        .andExpect(jsonPath("$.totalRefundedVnd").value(160_000))
        .andExpect(jsonPath("$.totalCancellationFeesVnd").value(40_000));

    // 3. Other photographer sees 0 rows and all-zero summary
    mockMvc
        .perform(
            get("/api/v1/me/transactions")
                .header(HttpHeaders.AUTHORIZATION, bearer(otherPhotographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));

    mockMvc
        .perform(
            get("/api/v1/me/transactions/summary")
                .header(HttpHeaders.AUTHORIZATION, bearer(otherPhotographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalPaidVnd").value(0))
        .andExpect(jsonPath("$.totalRefundedVnd").value(0))
        .andExpect(jsonPath("$.totalCancellationFeesVnd").value(0));

    // 4. from > to -> 400
    mockMvc
        .perform(
            get("/api/v1/me/transactions")
                .param("from", today.toString())
                .param("to", today.minusDays(1).toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

    // 5. Lab Owner -> 403
    mockMvc
        .perform(
            get("/api/v1/me/transactions")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden());
  }

  private long insertCancelledOrder(
      long photographerId, long totalVnd, long feeVnd, Instant cancelledAt) {
    String code = "ORDP07" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    Timestamp ts = Timestamp.from(cancelledAt);
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders (
          order_code, idempotency_key, photographer_account_id, film_lab_id,
          service_tier, payment_method, film_handover_method, status,
          estimated_total_vnd, expected_return_at,
          cancelled_at, cancelled_by_account_id, cancellation_reason, cancellation_fee_vnd
        ) VALUES (?, ?, ?, ?, 'STANDARD', 'ONLINE', 'SELF_DROP_OFF', 'CANCELLED', ?, ?, ?, ?, 'Huỷ đơn test P07', ?)
        RETURNING id
        """,
        Long.class,
        code,
        UUID.randomUUID(),
        photographerId,
        labId,
        totalVnd,
        ts,
        ts,
        photographerId,
        feeVnd);
  }

  private long insertConsignmentSale(long buyerId, long priceVnd, Instant at) {
    String bookingCode = "BKP07" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    Timestamp ts = Timestamp.from(at);
    long bookingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_bookings (
              booking_code, seller_account_id, film_lab_id, slot_start_at, slot_end_at, status, checked_in_at
            ) VALUES (?, ?, ?, ?, ?, 'CHECKED_IN', ?)
            RETURNING id
            """,
            Long.class,
            bookingCode,
            otherPhotographer.getId(),
            labId,
            ts,
            Timestamp.from(at.plusSeconds(3600)),
            ts);

    long itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items (
              consignment_booking_id, item_type, item_name, seller_description,
              desired_price_vnd, agreed_price_vnd, price_agreed_at, status
            ) VALUES (?, 'CAMERA_BODY', 'Nikon FM2', 'Tình trạng hoạt động tốt kiểm thử P07', ?, ?, ?, 'SOLD')
            RETURNING id
            """,
            Long.class,
            bookingId,
            priceVnd,
            priceVnd,
            ts);

    Timestamp expiresAt = Timestamp.from(at.plusSeconds(86400L * 60));
    long listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings (
              consignment_item_id, film_lab_id, title, description, price_vnd,
              is_pickup_at_lab, is_delivery_available, status, consignment_started_at, expires_at, published_at
            ) VALUES (?, ?, 'Nikon FM2 Test P07', 'Mô tả máy ảnh Nikon FM2 phục vụ kiểm thử tích hợp lịch sử giao dịch P07.', ?, true, false, 'SOLD', ?, ?, ?)
            RETURNING id
            """,
            Long.class,
            itemId,
            labId,
            priceVnd,
            ts,
            expiresAt,
            ts);

    long consignmentFee = 150_000L;
    long commission = 75_000L;
    long sellerPayout = priceVnd - consignmentFee - commission;
    String saleCode = "SALP07" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO consignment_sales (
          sale_code, idempotency_key, consignment_listing_id, film_lab_id, buyer_account_id,
          payment_method, handover_method, status, item_price_vnd, shipping_fee_vnd, total_vnd,
          payment_due_at, consignment_fee_rate, consignment_fee_vnd, commission_rate, commission_vnd, seller_payout_vnd
        ) VALUES (?, ?, ?, ?, ?, 'ONLINE', 'PICKUP_AT_LAB', 'AWAITING_HANDOVER', ?, 0, ?, ?, 10.00, ?, 5.00, ?, ?)
        RETURNING id
        """,
        Long.class,
        saleCode,
        UUID.randomUUID(),
        listingId,
        labId,
        buyerId,
        priceVnd,
        priceVnd,
        Timestamp.from(at.plusSeconds(900)),
        consignmentFee,
        commission,
        sellerPayout);
  }

  private long insertOrderPayment(
      long orderId,
      PaymentPurpose purpose,
      PaymentDirection direction,
      PaymentStatus status,
      long amountVnd,
      Instant at,
      Long refundedPaymentId) {
    Payment p = new Payment();
    p.setTransactionCode("TXP07" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
    p.setPurpose(purpose);
    p.setDirection(direction);
    p.setMethod(PaymentMethod.VNPAY);
    p.setStatus(status);
    p.setAmountVnd(amountVnd);
    p.setServiceOrderId(orderId);
    p.setCounterpartyAccountId(photographer.getId());
    p.setRefundedPaymentId(refundedPaymentId);
    p.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    if (direction == PaymentDirection.IN) {
      p.setPaymentUrlExpiresAt(at.plusSeconds(900));
    }
    if (status == PaymentStatus.SUCCEEDED) {
      p.setSucceededAt(at);
    }
    return paymentRepository.saveAndFlush(p).getId();
  }

  private void insertSalePayment(
      long saleId,
      PaymentPurpose purpose,
      PaymentDirection direction,
      PaymentStatus status,
      long amountVnd,
      Instant at) {
    Payment p = new Payment();
    p.setTransactionCode("TXP07" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
    p.setPurpose(purpose);
    p.setDirection(direction);
    p.setMethod(PaymentMethod.VNPAY);
    p.setStatus(status);
    p.setAmountVnd(amountVnd);
    p.setConsignmentSaleId(saleId);
    p.setCounterpartyAccountId(photographer.getId());
    p.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);
    if (direction == PaymentDirection.IN) {
      p.setPaymentUrlExpiresAt(at.plusSeconds(900));
    }
    if (status == PaymentStatus.SUCCEEDED) {
      p.setSucceededAt(at);
    }
    paymentRepository.saveAndFlush(p);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
