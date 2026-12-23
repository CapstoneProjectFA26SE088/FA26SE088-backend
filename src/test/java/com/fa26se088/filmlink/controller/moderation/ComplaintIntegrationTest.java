package com.fa26se088.filmlink.controller.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import com.fa26se088.filmlink.service.moderation.ComplaintService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** P03 · UC51 / UC52 integration tests on PostgreSQL test schema. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ComplaintIntegrationTest {

  private static final byte[] VALID_PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(
      StandardCharsets.US_ASCII);

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ServiceOrderService serviceOrderService;
  @Autowired private ComplaintService complaintService;

  private FilmLabFixture fixture;
  private UserAccount admin;
  private UserAccount owner;
  private UserAccount photographer;
  private UserAccount stranger;
  private long labId;
  private final List<Long> labIds = new ArrayList<>();
  private final List<Long> accountIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    admin = createAccount(UserAccountRole.ADMIN, "Admin P03");
    owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Owner P03");
    photographer = createAccount(UserAccountRole.PHOTOGRAPHER, "Photographer P03");
    stranger = createAccount(UserAccountRole.PHOTOGRAPHER, "Stranger P03");
    labId = fixture.createLab(owner, "Lab P03");
    labIds.add(labId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      jdbcTemplate.update(
          "UPDATE service_orders SET delivered_at = now() WHERE film_lab_id = ?", id);
      jdbcTemplate.update(
          "UPDATE complaints SET status = 'OPEN', information_requested_at = NULL,"
              + " information_due_at = NULL, information_target_party = NULL,"
              + " information_request_message = NULL"
              + " WHERE service_order_id IN ("
              + orderIds
              + ") AND status = 'AWAITING_INFORMATION'");
    }
    labIds.clear();
    accountIds.clear();
  }

  @Test
  @DisplayName("P03-IT-01 Mở khiếu nại kèm PDF (201), người ngoài 404, trùng loại gộp (200), auto-close bỏ qua đơn có khiếu nại mở")
  void submitMergeAndAutoCloseSkip() throws Exception {
    long orderId = insertOrder("ONLINE", "DELIVERED", 220_000L, false);
    jdbcTemplate.update(
        "UPDATE service_orders SET delivered_at = now() - interval '10 days' WHERE id = ?",
        orderId);

    // Người ngoài -> 404
    mockMvc
        .perform(
            multipart("/api/v1/complaints")
                .file(jsonPart("data", """
                    {
                      "serviceOrderId": %d,
                      "complaintType": "DAMAGED_FILM",
                      "description": "Cuộn phim của tôi bị hỏng khi nhận lại từ lab."
                    }
                    """.formatted(orderId)))
                .header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
        .andExpect(status().isNotFound());

    // Photographer mở khiếu nại kèm PDF -> 201
    String created =
        mockMvc
            .perform(
                multipart("/api/v1/complaints")
                    .file(jsonPart("data", """
                        {
                          "serviceOrderId": %d,
                          "complaintType": "DAMAGED_FILM",
                          "description": "Cuộn phim của tôi bị trầy xước rất nặng khi nhận lại."
                        }
                        """.formatted(orderId)))
                    .file(new MockMultipartFile("evidence", "proof.pdf", "application/pdf", VALID_PDF))
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.evidenceFiles.length()").value(1))
            .andExpect(jsonPath("$.orderEvidence.serviceOrderId").value(orderId))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long complaintId = ((Number) JsonPath.read(created, "$.id")).longValue();

    // Lab gửi trùng loại -> gộp thành statement & trả 200 cùng ID
    mockMvc
        .perform(
            multipart("/api/v1/complaints")
                .file(jsonPart("data", """
                    {
                      "serviceOrderId": %d,
                      "complaintType": "DAMAGED_FILM",
                      "description": "Lab xác nhận đã kiểm tra ảnh bàn giao lúc nhận phim từ khách."
                    }
                    """.formatted(orderId)))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(complaintId))
        .andExpect(jsonPath("$.statements.length()").value(1));

    // autoCloseDeliveredOrders phải bỏ qua đơn đang có khiếu nại mở
    serviceOrderService.autoCloseDeliveredOrders();
    String orderStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
    assertThat(orderStatus).isEqualTo("DELIVERED");

    // Non-Admin truy cập /admin/complaints -> 403
    mockMvc
        .perform(
            get("/api/v1/admin/complaints")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("P03-IT-02 Yêu cầu thông tin + timeout về OPEN, hoàn tiền PAY_AT_LAB tạo AWAITING_MANUAL và điều chỉnh hoa hồng gắn complaint_id")
  void infoTimeoutPayAtLabRefundAndCommissionAdjustment() throws Exception {
    long orderId = insertOrder("PAY_AT_LAB", "CLOSED", 200_000L, false);
    // Insert SUCCEEDED PAY_AT_LAB payment & SETTLED commission
    jdbcTemplate.update(
        """
        INSERT INTO payments (
            transaction_code, purpose, direction, method, status, amount_vnd,
            service_order_id, counterparty_account_id, recorded_by_account_id,
            confirmation_status, confirmation_due_at, confirmed_at, succeeded_at
        ) VALUES (?, 'ORDER_PAYMENT', 'IN', 'PAY_AT_LAB', 'SUCCEEDED', 200000,
                  ?, ?, ?, 'CONFIRMED', now() + interval '7 days', now(), now())
        """,
        "PLP03" + UUID.randomUUID().toString().substring(0, 8),
        orderId,
        photographer.getId(),
        owner.getId());
    jdbcTemplate.update(
        """
        INSERT INTO commissions (
            kind, film_lab_id, service_order_id, base_amount_vnd, rate_percent,
            amount_vnd, collection_mode, status, eligible_at
        ) VALUES ('ORDER', ?, ?, 200000, 10.00, 20000, 'DEDUCTED', 'SETTLED', now())
        """,
        labId,
        orderId);

    // Mở khiếu nại
    String created =
        mockMvc
            .perform(
                multipart("/api/v1/complaints")
                    .file(jsonPart("data", """
                        {
                          "serviceOrderId": %d,
                          "complaintType": "REFUND_REQUEST",
                          "description": "Đề nghị hoàn một phần tiền do kết quả scan bị sai màu nặng."
                        }
                        """.formatted(orderId)))
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long complaintId = ((Number) JsonPath.read(created, "$.id")).longValue();

    // Admin yêu cầu thông tin -> AWAITING_INFORMATION
    mockMvc
        .perform(
            post("/api/v1/admin/complaints/" + complaintId + "/information-requests")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"targetParty": "FILM_LAB", "message": "Vui lòng cung cấp thêm ảnh kiểm tra chất lượng."}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"));

    // Đẩy hạn về quá khứ và chạy timeout job -> quay về OPEN
    jdbcTemplate.update(
        "UPDATE complaints SET information_due_at = now() - interval '1 hour' WHERE id = ?",
        complaintId);
    assertThat(complaintService.processExpiredInformationRequests()).isGreaterThanOrEqualTo(1);

    String statusAfterTimeout =
        jdbcTemplate.queryForObject(
            "SELECT status FROM complaints WHERE id = ?", String.class, complaintId);
    assertThat(statusAfterTimeout).isEqualTo("OPEN");

    // Admin giải quyết: PARTIALLY_UPHELD + refund 100k (PAY_AT_LAB -> AWAITING_MANUAL) + waiveCommission
    mockMvc
        .perform(
            post("/api/v1/admin/complaints/" + complaintId + "/resolution")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "conclusion": "PARTIALLY_UPHELD",
                      "reason": "Xác nhận lỗi xử lý một phần thuộc về lab, hoàn 100k và miễn hoa hồng.",
                      "refundAmountVnd": 100000,
                      "waiveCommission": true
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RESOLVED"))
        .andExpect(jsonPath("$.refundAmountVnd").value(100000))
        .andExpect(jsonPath("$.commissionWaived").value(true));

    String refundStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_REFUND'",
            String.class,
            orderId);
    assertThat(refundStatus).isEqualTo("AWAITING_MANUAL");

    Long adjustmentAmount =
        jdbcTemplate.queryForObject(
            "SELECT amount_vnd FROM commissions WHERE complaint_id = ? AND kind = 'ADJUSTMENT'",
            Long.class,
            complaintId);
    assertThat(adjustmentAmount).isEqualTo(-20_000L);
  }

  @Test
  @DisplayName("P03-IT-03 Phản đối PAY_AT_LAB tự động tạo khiếu nại PAYMENT_DISPUTE qua PayAtLabCollectionDisputedEvent")
  void payAtLabDispute_autoCreatesPaymentDisputeComplaint() throws Exception {
    long orderId = insertOrder("PAY_AT_LAB", "IN_PROCESSING", 180_000L, false);

    mockMvc
        .perform(
            post("/api/v1/lab/orders/" + orderId + "/pay-at-lab-collection")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amountVnd": 180000}
                    """))
        .andExpect(status().isCreated());

    mockMvc
        .perform(
            post("/api/v1/orders/" + orderId + "/pay-at-lab-collection/dispute")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"reason": "Tôi chưa hề thanh toán khoản tiền mặt 180000 VND này tại lab."}
                    """))
        .andExpect(status().isOk());

    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM complaints WHERE service_order_id = ? AND complaint_type = 'PAYMENT_DISPUTE'",
            Integer.class,
            orderId);
    assertThat(count).isEqualTo(1);
  }

  @Test
  @DisplayName("P03-IT-04 File 11MB trả 400 COMPLAINT_EVIDENCE_INVALID (không bị 413)")
  void oversized11MbFile_returns400() throws Exception {
    long orderId = insertOrder("ONLINE", "DELIVERED", 120_000L, false);
    byte[] elevenMb = new byte[11 * 1024 * 1024];
    elevenMb[0] = '%';
    elevenMb[1] = 'P';
    elevenMb[2] = 'D';
    elevenMb[3] = 'F';
    elevenMb[4] = '-';

    mockMvc
        .perform(
            multipart("/api/v1/complaints")
                .file(jsonPart("data", """
                    {
                      "serviceOrderId": %d,
                      "complaintType": "OTHER",
                      "description": "Gửi thử file vượt dung lượng 10MB để kiểm tra mã lỗi 400."
                    }
                    """.formatted(orderId)))
                .file(new MockMultipartFile("evidence", "huge.pdf", "application/pdf", elevenMb))
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("COMPLAINT_EVIDENCE_INVALID"));
  }

  private UserAccount createAccount(UserAccountRole role, String fullName) {
    UserAccount account = new UserAccount();
    account.setEmail("p03-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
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

  private long insertOrder(String paymentMethod, String status, long totalVnd, boolean expired) {
    String code = "ORD-P03-" + UUID.randomUUID().toString().substring(0, 8);
    Long id =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders (
                order_code, idempotency_key, photographer_account_id, film_lab_id,
                payment_method, film_handover_method, service_tier, status,
                estimated_total_vnd, final_total_vnd, price_locked_at, expected_return_at, closed_at
            ) VALUES (?, ?, ?, ?, ?, 'SELF_DROP_OFF', 'STANDARD', ?, ?, ?, now(), now() + interval '5 days',
                CASE WHEN ? = 'CLOSED' THEN now() - (? * interval '1 day') ELSE NULL END)
            RETURNING id
            """,
            Long.class,
            code,
            UUID.randomUUID(),
            photographer.getId(),
            labId,
            paymentMethod,
            status,
            totalVnd,
            totalVnd,
            status,
            expired ? 35 : 2);
    return id != null ? id : 0L;
  }

  private static MockMultipartFile jsonPart(String name, String json) {
    return new MockMultipartFile(
        name, "", MediaType.APPLICATION_JSON_VALUE, json.getBytes(StandardCharsets.UTF_8));
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
