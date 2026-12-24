package com.fa26se088.filmlink.controller.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P11 · UC66 Yêu cầu trả hàng ký gửi trong cửa sổ 7 ngày (BR-56). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsignmentReturnIntegrationTest {

  private static final byte[] JPEG_BYTES =
      new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46};

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long labOwnerId;
  private Long sellerId;
  private Long buyerId;
  private Long adminId;
  private Long labId;
  private Long appId;
  private Long bookingId;
  private Long itemId;
  private Long reportId;
  private Long listingId;
  private Long saleId;

  private String labToken;
  private String buyerToken;
  private String adminToken;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    String labEmail = "p11-lab-" + tag + "@test.com";
    String sellerEmail = "p11-seller-" + tag + "@test.com";
    String buyerEmail = "p11-buyer-" + tag + "@test.com";
    String adminEmail = "p11-admin-" + tag + "@test.com";

    labOwnerId = createUser(labEmail, "Lab P11", UserAccountRole.FILM_LAB_OWNER);
    sellerId = createUser(sellerEmail, "Seller P11", UserAccountRole.PHOTOGRAPHER);
    buyerId = createUser(buyerEmail, "Buyer P11", UserAccountRole.PHOTOGRAPHER);
    adminId = createUser(adminEmail, "Admin P11", UserAccountRole.ADMIN);

    labToken = jwtTokenProvider.generateAccessToken(labOwnerId, labEmail, UserAccountRole.FILM_LAB_OWNER);
    buyerToken = jwtTokenProvider.generateAccessToken(buyerId, buyerEmail, UserAccountRole.PHOTOGRAPHER);
    adminToken = jwtTokenProvider.generateAccessToken(adminId, adminEmail, UserAccountRole.ADMIN);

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
            "AP11-" + tag,
            "Lab P11 " + tag,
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
            "Lab P11 " + tag);

    Instant now = Instant.now();
    bookingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_bookings (
              booking_code, seller_account_id, film_lab_id,
              slot_start_at, slot_end_at, status, checked_in_at
            ) VALUES (?, ?, ?, ?, ?, 'CHECKED_IN', ?)
            RETURNING id
            """,
            Long.class,
            "CBK-P11-" + tag,
            sellerId,
            labId,
            Timestamp.from(now.minus(5, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(5, ChronoUnit.DAYS).plus(1, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(5, ChronoUnit.DAYS)));

    itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items (
              consignment_booking_id, item_type, item_name, seller_description,
              desired_price_vnd, status, agreed_price_vnd, price_agreed_at
            ) VALUES (?, 'LENS', 'Nikkor 50mm f1.4',
              'Ống kính tiêu cự chuẩn 50mm đã được kiểm định kỹ càng, vòng lấy nét mượt mà.',
              3200000, 'SOLD', 3000000, ?)
            RETURNING id
            """,
            Long.class,
            bookingId,
            Timestamp.from(now.minus(4, ChronoUnit.DAYS)));

    reportId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO condition_reports (
              consignment_item_id, overall_grade, conclusion, inspector_account_id, inspected_at
            ) VALUES (?, 'A', 'ACCEPTED', ?, ?)
            RETURNING id
            """,
            Long.class,
            itemId,
            labOwnerId,
            Timestamp.from(now.minus(4, ChronoUnit.DAYS)));

    listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings (
              consignment_item_id, film_lab_id, title, description, price_vnd,
              is_pickup_at_lab, is_delivery_available, status,
              consignment_started_at, expires_at, extension_count, published_at, version
            ) VALUES (?, ?, 'Nikkor 50mm f1.4 AIS',
              'Ống kính tiêu cự chuẩn 50mm đã được kiểm định kỹ càng, vòng lấy nét mượt mà.',
              3000000, true, false, 'SOLD', ?, ?, 0, ?, 0)
            RETURNING id
            """,
            Long.class,
            itemId,
            labId,
            Timestamp.from(now.minus(4, ChronoUnit.DAYS)),
            Timestamp.from(now.plus(56, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(4, ChronoUnit.DAYS)));

    saleId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_sales (
              sale_code, idempotency_key, consignment_listing_id, film_lab_id, buyer_account_id,
              payment_method, handover_method, status,
              item_price_vnd, shipping_fee_vnd, total_vnd,
              handed_over_at, return_window_ends_at,
              consignment_fee_rate, consignment_fee_vnd, commission_rate, commission_vnd, seller_payout_vnd, version
            ) VALUES (?, ?, ?, ?, ?, 'PAY_AT_LAB', 'PICKUP_AT_LAB', 'COMPLETED',
              3000000, 0, 3000000, ?, ?, 10.00, 300000, 5.00, 150000, 2550000, 0)
            RETURNING id
            """,
            Long.class,
            "CS-P11-" + tag,
            UUID.randomUUID(),
            listingId,
            labId,
            buyerId,
            Timestamp.from(now.minus(2, ChronoUnit.DAYS)),
            Timestamp.from(now.plus(5, ChronoUnit.DAYS)));

    // Record PAY_AT_LAB SALE_PAYMENT so B1 refund path is exercised end-to-end
    jdbcTemplate.update(
        """
        INSERT INTO payments (
          transaction_code, consignment_sale_id, counterparty_account_id,
          purpose, direction, method, amount_vnd, status,
          recorded_by_account_id, succeeded_at
        ) VALUES (?, ?, ?, 'SALE_PAYMENT', 'IN', 'PAY_AT_LAB', 3000000, 'SUCCEEDED', ?, ?)
        """,
        "PAY-P11-" + tag,
        saleId,
        buyerId,
        labOwnerId,
        Timestamp.from(now.minus(2, ChronoUnit.DAYS)));

    // Record OPEN SALE commission so BR-56 waiver is verified
    jdbcTemplate.update(
        """
        INSERT INTO commissions (
          kind, film_lab_id, consignment_sale_id, base_amount_vnd, rate_percent, amount_vnd,
          collection_mode, status, eligible_at
        ) VALUES ('SALE', ?, ?, 3000000, 5.00, 150000, 'DEBT', 'OPEN', ?)
        """,
        labId,
        saleId,
        Timestamp.from(now.plus(5, ChronoUnit.DAYS)));
  }

  @AfterEach
  void tearDown() {
    transactionTemplate.executeWithoutResult(
        status -> {
          jdbcTemplate.update(
              "UPDATE consignment_listings SET status = 'HIDDEN', hidden_reason = 'cleanup' WHERE id = ?",
              listingId);
        });
  }

  @Test
  @DisplayName("P11-01 Buyer creates return request <=7d (201), duplicate returns 409, Lab accepts (B1 refund + BR-56) & completes")
  void createAcceptAndCompleteFlow() throws Exception {
    MockMultipartFile data =
        new MockMultipartFile(
            "data",
            "data.json",
            MediaType.APPLICATION_JSON_VALUE,
            "{\"reason\":\"Ống kính có vết mốc rễ tre bên trong không giống biên bản kiểm định ban đầu.\"}"
                .getBytes(StandardCharsets.UTF_8));
    MockMultipartFile photo1 =
        new MockMultipartFile("photos", "p1.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);
    MockMultipartFile photo2 =
        new MockMultipartFile("photos", "p2.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);

    // < 2 photos returns 400
    mockMvc
        .perform(
            multipart("/api/v1/consignment-sales/{id}/return-requests", saleId)
                .file(data)
                .file(photo1)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
        .andExpect(status().isBadRequest());

    // Valid 2 photos returns 201
    MvcResult createRes =
        mockMvc
            .perform(
                multipart("/api/v1/consignment-sales/{id}/return-requests", saleId)
                    .file(data)
                    .file(photo1)
                    .file(photo2)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.photos.length()").value(2))
            .andReturn();

    Long requestId =
        ((Number) JsonPath.read(createRes.getResponse().getContentAsString(), "$.id")).longValue();

    // Duplicate returns 409
    mockMvc
        .perform(
            multipart("/api/v1/consignment-sales/{id}/return-requests", saleId)
                .file(data)
                .file(photo1)
                .file(photo2)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
        .andExpect(status().isConflict());

    // Lab lists return requests
    mockMvc
        .perform(
            get("/api/v1/lab/consignments/return-requests")
                .param("status", "PENDING")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(requestId));

    // Lab accepts -> ACCEPTED, PAY_AT_LAB SALE_REFUND created cleanly (B1 fix), commission zeroed (BR-56)
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/return-requests/{id}/accept", requestId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));

    Integer refundCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM payments WHERE consignment_sale_id = ? AND purpose = 'SALE_REFUND' AND status = 'AWAITING_MANUAL'",
            Integer.class,
            saleId);
    Long commissionAmt =
        jdbcTemplate.queryForObject(
            "SELECT amount_vnd FROM commissions WHERE consignment_sale_id = ? AND kind = 'SALE'",
            Long.class,
            saleId);
    assertThat(refundCount).isEqualTo(1);
    assertThat(commissionAmt).isEqualTo(0L);

    // Lab completes -> COMPLETED & item AWAITING_COLLECTION
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/return-requests/{id}/complete", requestId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    String itemStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_items WHERE id = ?", String.class, itemId);
    assertThat(itemStatus).isEqualTo("AWAITING_COLLECTION");
  }

  @Test
  @DisplayName("P11-02 Day 8 past return_window_ends_at returns 422 CONSIGNMENT_RETURN_WINDOW_EXPIRED")
  void pastReturnWindowReturns422() throws Exception {
    jdbcTemplate.update(
        "UPDATE consignment_sales SET return_window_ends_at = ? WHERE id = ?",
        Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)),
        saleId);

    MockMultipartFile data =
        new MockMultipartFile(
            "data",
            "data.json",
            MediaType.APPLICATION_JSON_VALUE,
            "{\"reason\":\"Ống kính có vết mốc rễ tre bên trong không giống biên bản kiểm định ban đầu.\"}"
                .getBytes(StandardCharsets.UTF_8));
    MockMultipartFile photo1 =
        new MockMultipartFile("photos", "p1.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);
    MockMultipartFile photo2 =
        new MockMultipartFile("photos", "p2.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);

    mockMvc
        .perform(
            multipart("/api/v1/consignment-sales/{id}/return-requests", saleId)
                .file(data)
                .file(photo1)
                .file(photo2)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("CONSIGNMENT_RETURN_WINDOW_EXPIRED"));
  }

  @Test
  @DisplayName("P11-03 Lab reject escalates to ITEM_CONDITION complaint and Admin resolve updates return request")
  void rejectEscalatesAndAdminResolveCallback() throws Exception {
    MockMultipartFile data =
        new MockMultipartFile(
            "data",
            "data.json",
            MediaType.APPLICATION_JSON_VALUE,
            "{\"reason\":\"Ống kính có vết mốc rễ tre bên trong không giống biên bản kiểm định ban đầu.\"}"
                .getBytes(StandardCharsets.UTF_8));
    MockMultipartFile photo1 =
        new MockMultipartFile("photos", "p1.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);
    MockMultipartFile photo2 =
        new MockMultipartFile("photos", "p2.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);

    MvcResult createRes =
        mockMvc
            .perform(
                multipart("/api/v1/consignment-sales/{id}/return-requests", saleId)
                    .file(data)
                    .file(photo1)
                    .file(photo2)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
            .andExpect(status().isCreated())
            .andReturn();
    Long requestId =
        ((Number) JsonPath.read(createRes.getResponse().getContentAsString(), "$.id")).longValue();

    // Lab rejects -> ESCALATED + ITEM_CONDITION complaint created
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/return-requests/{id}/reject", requestId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Thiết bị lúc bàn giao tại quầy đã được người mua kiểm tra kỹ không có mốc.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ESCALATED"));

    Long complaintId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM complaints WHERE consignment_sale_id = ? AND complaint_type = 'ITEM_CONDITION'",
            Long.class,
            saleId);
    assertThat(complaintId).isNotNull();

    // Admin resolves complaint FULLY_UPHELD -> return request transitions to ACCEPTED + refund created
    mockMvc
        .perform(
            post("/api/v1/admin/complaints/{id}/resolution", complaintId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "conclusion": "FULLY_UPHELD",
                      "reason": "Ảnh đối chiếu cho thấy vết mốc tồn tại từ trước khi bàn giao cho người mua.",
                      "refundAmountVnd": 3000000,
                      "waiveCommission": false
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RESOLVED"));

    String returnStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_return_requests WHERE id = ?",
            String.class,
            requestId);
    assertThat(returnStatus).isEqualTo("ACCEPTED");
  }

  private Long createUser(String email, String fullName, UserAccountRole role) {
    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash("hashed");
    account.setFullName(fullName);
    account.setRole(role);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(Instant.now());
    account.setTermsAcceptedAt(Instant.now());
    return userAccountRepository.save(account).getId();
  }
}
