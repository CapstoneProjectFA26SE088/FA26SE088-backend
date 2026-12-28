package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import java.time.Instant;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** P01 · UC31 + BR-24 + UH-22 integration tests on PostgreSQL test schema. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderPayAtLabIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ServiceOrderService serviceOrderService;
  @Autowired private OrderPayAtLabPaymentService orderPayAtLabPaymentService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount otherOwner;
  private UserAccount photographer;
  private long labId;
  private final List<Long> labIds = new ArrayList<>();
  private final List<Long> accountIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Owner P01");
    otherOwner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Other Owner P01");
    photographer = createAccount(UserAccountRole.PHOTOGRAPHER, "Photographer P01");
    labId = fixture.createLab(owner, "Lab P01");
    labIds.add(labId);
    long otherLabId = fixture.createLab(otherOwner, "Other Lab P01");
    labIds.add(otherLabId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      jdbcTemplate.update(
          "UPDATE service_orders SET delivered_at = now() WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "UPDATE payments SET confirmation_status = 'CONFIRMED', confirmed_at = COALESCE(confirmed_at, now())"
              + " WHERE service_order_id IN ("
              + orderIds
              + ") AND confirmation_status = 'AWAITING_CONFIRMATION'");
    }
    labIds.clear();
    accountIds.clear();
  }

  @Test
  @DisplayName("P01-IT-01 Ghi nhận PAY_AT_LAB hợp lệ, sai số tiền 422, lab khác 404, ONLINE 409, xác nhận mở khoá đóng đơn")
  void recordConfirmAndCloseFlow() throws Exception {
    long orderId = insertOrder("PAY_AT_LAB", "DELIVERED", 220_000L, 220_000L);
    long onlineOrderId = insertOrder("ONLINE", "DELIVERED", 220_000L, 220_000L);

    // Sai số tiền -> 422
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 100000}
                    """))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("PAY_AT_LAB_AMOUNT_MISMATCH"));

    // Lab khác -> 404
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(otherOwner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 220000}
                    """))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));

    // Đơn ONLINE -> 409
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + onlineOrderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 220000}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("PAY_AT_LAB_NOT_ALLOWED"));

    // Chưa xác nhận -> confirmReceipt bị chặn 409 ORDER_PAY_AT_LAB_NOT_CONFIRMED
    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/confirm-receipt")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_PAY_AT_LAB_NOT_CONFIRMED"));

    // Ghi nhận hợp lệ -> 201
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 220000, "note": "Thu tiền mặt tại quầy"}
                    """))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.amountVnd").value(220000))
        .andExpect(jsonPath("$.confirmationStatus").value("AWAITING_CONFIRMATION"));

    // Chi tiết đơn của Photographer và Lab đều có payAtLabCollection
    mockMvc
        .perform(
            get("/api/v1/orders/" + orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.payAtLabCollection.confirmationStatus").value("AWAITING_CONFIRMATION"));

    mockMvc
        .perform(
            get("/api/v1/lab/orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.payAtLabCollection.amountVnd").value(220000));

    // Photographer xác nhận -> 200 CONFIRMED
    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/pay-at-lab-collection/confirm")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmationStatus").value("CONFIRMED"));

    // Giờ confirmReceipt thành công -> CLOSED & sinh hoa hồng DEBT
    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/confirm-receipt")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));

    String commissionMode =
        jdbcTemplate.queryForObject(
            "SELECT collection_mode FROM commissions WHERE service_order_id = ? AND kind = 'ORDER'",
            String.class,
            orderId);
    assertThat(commissionMode).isEqualTo("DEBT");
  }

  @Test
  @DisplayName("P01-IT-02 Phản đối (DISPUTED) cho phép ghi lại đúng 1 lần, lần 3 trả 409")
  void disputeAllowsSingleReRecord() throws Exception {
    long orderId = insertOrder("PAY_AT_LAB", "IN_PROCESSING", 150_000L, 150_000L);

    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 150000}
                    """))
        .andExpect(status().isCreated());

    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/pay-at-lab-collection/dispute")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"reason": "Tôi chưa thanh toán tại lab, đề nghị kiểm tra lại biên nhận."}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmationStatus").value("DISPUTED"));

    // Ghi lại lần 2 -> 201 (tạo dòng payment mới)
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 150000}
                    """))
        .andExpect(status().isCreated());

    // Phản đối lần 2 -> 200
    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/pay-at-lab-collection/dispute")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"reason": "Vẫn sai thông tin thu tiền, tôi chưa hề thanh toán lần nào."}
                    """))
        .andExpect(status().isOk());

    // Ghi lại lần 3 -> 409 PAY_AT_LAB_ALREADY_RECORDED
    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 150000}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("PAY_AT_LAB_ALREADY_RECORDED"));

    Integer rowCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM payments WHERE service_order_id = ? AND method = 'PAY_AT_LAB'",
            Integer.class,
            orderId);
    assertThat(rowCount).isEqualTo(2);
  }

  @Test
  @DisplayName("P01-IT-03 autoCloseDeliveredOrders tự đóng PAY_AT_LAB đã CONFIRMED và bỏ qua đơn chưa xác nhận")
  void autoCloseDeliveredOrders_closesConfirmedPayAtLabAndSkipsUnconfirmed() throws Exception {
    long confirmedOrder = insertOrder("PAY_AT_LAB", "DELIVERED", 180_000L, 180_000L);
    long unconfirmedOrder = insertOrder("PAY_AT_LAB", "DELIVERED", 180_000L, 180_000L);
    jdbcTemplate.update(
        "UPDATE service_orders SET delivered_at = now() - interval '10 days' WHERE id IN (?, ?)",
        confirmedOrder,
        unconfirmedOrder);

    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + confirmedOrder + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 180000}
                    """))
        .andExpect(status().isCreated());
    mockMvc
        .perform(
            post("/api/v1/orders/" + confirmedOrder + "/pay-at-lab-collection/confirm")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk());

    serviceOrderService.autoCloseDeliveredOrders();

    String confirmedStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM service_orders WHERE id = ?", String.class, confirmedOrder);
    String unconfirmedStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM service_orders WHERE id = ?", String.class, unconfirmedOrder);
    assertThat(confirmedStatus).isEqualTo("CLOSED");
    assertThat(unconfirmedStatus).isEqualTo("DELIVERED");
    assertThat(orderPayAtLabPaymentService.hasConfirmedCollection(confirmedOrder)).isTrue();
  }

  private UserAccount createAccount(UserAccountRole role, String fullName) {
    UserAccount account = new UserAccount();
    account.setEmail("p01-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
    account.setPasswordHash("hash");
    account.setFullName(fullName);
    account.setRole(role);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(Instant.now());
    account.setTermsAcceptedAt(Instant.now());
    UserAccount saved = userAccountRepository.saveAndFlush(account);
    accountIds.add(saved.getId());
    return saved;
  }

  private long insertOrder(
      String paymentMethod, String status, long estimatedTotal, long finalTotal) {
    String code = "ORD-P01-" + UUID.randomUUID().toString().substring(0, 8);
    Long id =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders (
                order_code, idempotency_key, photographer_account_id, film_lab_id,
                payment_method, film_handover_method, service_tier, status,
                estimated_total_vnd, final_total_vnd, price_locked_at, expected_return_at, delivered_at
            ) VALUES (?, ?, ?, ?, ?, 'SELF_DROP_OFF', 'STANDARD', ?, ?, ?, now(), now() + interval '5 days', now())
            RETURNING id
            """,
            Long.class,
            code,
            UUID.randomUUID(),
            photographer.getId(),
            labId,
            paymentMethod,
            status,
            estimatedTotal,
            finalTotal);
    return id != null ? id : 0L;
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
