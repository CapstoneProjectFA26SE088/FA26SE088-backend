package com.fa26se088.filmlink.controller.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.order.event.OrderAcceptedEvent;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P06 · UC21/UC27 Delivery (MOCK + Webhooks + Admin + Return Shipping). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "delivery.mock.webhook-secret=test-mock-secret-p06")
class DeliveryIntegrationTest {

  private static final byte[] MINIMAL_JPEG =
      new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, (byte) 0xFF, (byte) 0xD9};

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long photographerId;
  private Long otherUserId;
  private Long labOwnerId;
  private Long adminId;
  private Long labId;
  private String photographerToken;
  private String otherUserToken;
  private String labToken;
  private String adminToken;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    String photoEmail = "p06-photo-" + tag + "@test.com";
    String otherEmail = "p06-other-" + tag + "@test.com";
    String labEmail = "p06-lab-" + tag + "@test.com";
    String adminEmail = "p06-admin-" + tag + "@test.com";

    photographerId = createUser(photoEmail, "Photo P06", UserAccountRole.PHOTOGRAPHER);
    otherUserId = createUser(otherEmail, "Other P06", UserAccountRole.PHOTOGRAPHER);
    labOwnerId = createUser(labEmail, "Lab P06", UserAccountRole.FILM_LAB_OWNER);
    adminId = createUser(adminEmail, "Admin P06", UserAccountRole.ADMIN);

    photographerToken =
        jwtTokenProvider.generateAccessToken(photographerId, photoEmail, UserAccountRole.PHOTOGRAPHER);
    otherUserToken =
        jwtTokenProvider.generateAccessToken(otherUserId, otherEmail, UserAccountRole.PHOTOGRAPHER);
    labToken =
        jwtTokenProvider.generateAccessToken(labOwnerId, labEmail, UserAccountRole.FILM_LAB_OWNER);
    adminToken =
        jwtTokenProvider.generateAccessToken(adminId, adminEmail, UserAccountRole.ADMIN);

    Long labAppId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications (
              application_code, lab_name, tax_code, address_line, district, province,
              contact_email, contact_phone, status, reviewed_at
            ) VALUES (?, ?, ?, '45 Nguyen Hue', 'Quan 1', 'TP Ho Chi Minh', 'labp06@test.com', '0907654321', 'APPROVED', now())
            RETURNING id
            """,
            Long.class,
            "AP6-" + tag,
            "Lab P06 " + tag,
            String.valueOf(
                java.util.concurrent.ThreadLocalRandom.current()
                    .nextLong(1_000_000_000L, 9_999_999_999L)));
    labId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO film_labs (
              owner_account_id, lab_registration_application_id, lab_name, address_line, district, province,
              contact_email, contact_phone, is_accepting_orders
            ) VALUES (?, ?, ?, '45 Nguyen Hue', 'Quan 1', 'TP Ho Chi Minh', 'labp06@test.com', '0907654321', true)
            RETURNING id
            """,
            Long.class,
            labOwnerId,
            labAppId,
            "Lab P06 " + tag);
  }

  @Test
  @DisplayName("P06-IT1 OrderAcceptedEvent tạo TO_LAB MOCK-*, webhook hợp lệ/trùng/lùi trạng thái/sai secret(401)/provider lạ(404), TO_LAB DELIVERED không tự đổi trạng thái đơn")
  void orderAccepted_createsShipment_andWebhookLifecycle() throws Exception {
    Long orderId = insertOrder("ORD-P06A-" + shortTag(), "AWAITING_FILM", "PARCEL_SHIPPING");

    transactionTemplate.executeWithoutResult(
        s ->
            eventPublisher.publishEvent(
                new OrderAcceptedEvent(
                    orderId,
                    "ORD-P06A",
                    labId,
                    FilmHandoverMethod.PARCEL_SHIPPING,
                    Instant.now())));

    // Photographer & Lab read shipments; outsider gets 404
    mockMvc
        .perform(
            get("/api/v1/orders/{id}/shipments", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + photographerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].direction").value("TO_LAB"))
        .andExpect(jsonPath("$[0].provider").value("MOCK"))
        .andExpect(jsonPath("$[0].integrationMode").value("API"))
        .andExpect(jsonPath("$[0].status").value("CREATED"));

    mockMvc
        .perform(
            get("/api/v1/orders/{id}/shipments", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherUserToken))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(
            get("/api/v1/lab/orders/{id}/shipments", orderId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].direction").value("TO_LAB"));

    String providerCode =
        jdbcTemplate.queryForObject(
            "SELECT provider_order_code FROM shipments WHERE service_order_id = ?",
            String.class,
            orderId);
    assertThat(providerCode).startsWith("MOCK-");

    // Unknown provider -> 404
    mockMvc
        .perform(
            post("/api/v1/delivery/webhooks/unknown-carrier")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isNotFound());

    // Wrong webhook secret -> 401
    mockMvc
        .perform(
            post("/api/v1/delivery/webhooks/mock")
                .header("X-Webhook-Secret", "wrong-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"providerOrderCode":"%s","status":"DELIVERED","occurredAt":"2026-12-24T03:00:00Z"}
                    """
                        .formatted(providerCode)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("DELIVERY_WEBHOOK_UNAUTHORIZED"));

    // Valid DELIVERED webhook
    String deliveredBody =
        """
        {"providerOrderCode":"%s","status":"DELIVERED","occurredAt":"2026-12-24T03:00:00Z"}
        """
            .formatted(providerCode);
    mockMvc
        .perform(
            post("/api/v1/delivery/webhooks/mock")
                .header("X-Webhook-Secret", "test-mock-secret-p06")
                .contentType(MediaType.APPLICATION_JSON)
                .content(deliveredBody))
        .andExpect(status().isOk());

    // Duplicate webhook -> 200 idempotent
    mockMvc
        .perform(
            post("/api/v1/delivery/webhooks/mock")
                .header("X-Webhook-Secret", "test-mock-secret-p06")
                .contentType(MediaType.APPLICATION_JSON)
                .content(deliveredBody))
        .andExpect(status().isOk());

    // Out-of-order late IN_TRANSIT webhook -> 200 but does NOT regress DELIVERED
    mockMvc
        .perform(
            post("/api/v1/delivery/webhooks/mock")
                .header("X-Webhook-Secret", "test-mock-secret-p06")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"providerOrderCode":"%s","status":"IN_TRANSIT","occurredAt":"2026-12-24T02:55:00Z"}
                    """
                        .formatted(providerCode)))
        .andExpect(status().isOk());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM shipments WHERE service_order_id = ?", String.class, orderId))
        .isEqualTo("DELIVERED");
    // BR-25: TO_LAB DELIVERED does NOT auto-advance order status from AWAITING_FILM
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, orderId))
        .isEqualTo("AWAITING_FILM");
  }

  @Test
  @DisplayName("P06-IT2 Admin simulate LOST tạm ngưng đơn (SUSPENDED) và mở khoá tài khoản KHÔNG tự mở lại đơn LOST; manual-mode & status (BR-41)")
  void adminDelivery_simulateLostAndManualMode() throws Exception {
    Long orderId = insertOrder("ORD-P06B-" + shortTag(), "AWAITING_FILM", "PICKUP");
    transactionTemplate.executeWithoutResult(
        s ->
            eventPublisher.publishEvent(
                new OrderAcceptedEvent(
                    orderId, "ORD-P06B", labId, FilmHandoverMethod.PICKUP, Instant.now())));

    Long shipmentId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM shipments WHERE service_order_id = ?", Long.class, orderId);

    // Admin list shipments
    mockMvc
        .perform(
            get("/api/v1/admin/delivery/shipments?labId=" + labId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(shipmentId));

    // Manual status while still API -> 409
    mockMvc
        .perform(
            post("/api/v1/admin/delivery/shipments/{id}/status", shipmentId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_TRANSIT\",\"reason\":\"Cập nhật thủ công khi chưa bật MANUAL.\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SHIPMENT_STATUS_INVALID"));

    // Simulate LOST -> order SUSPENDED
    mockMvc
        .perform(
            post("/api/v1/admin/delivery/shipments/{id}/simulate", shipmentId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"LOST\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("LOST"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, orderId))
        .isEqualTo("SUSPENDED");

    // AccountUnlockedEvent MUST keep LOST order SUSPENDED
    eventPublisher.publishEvent(new AccountUnlockedEvent(photographerId, adminId));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM service_orders WHERE id = ?", String.class, orderId))
        .isEqualTo("SUSPENDED");

    // Test manual-mode & manual status update on a fresh shipment
    Long orderId2 = insertOrder("ORD-P06C-" + shortTag(), "AWAITING_FILM", "PICKUP");
    transactionTemplate.executeWithoutResult(
        s ->
            eventPublisher.publishEvent(
                new OrderAcceptedEvent(
                    orderId2, "ORD-P06C", labId, FilmHandoverMethod.PICKUP, Instant.now())));
    Long shipmentId2 =
        jdbcTemplate.queryForObject(
            "SELECT id FROM shipments WHERE service_order_id = ?", Long.class, orderId2);

    mockMvc
        .perform(
            post("/api/v1/admin/delivery/shipments/{id}/manual-mode", shipmentId2)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Đối tác giao nhận đang bảo trì API nên chuyển thủ công.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.integrationMode").value("MANUAL"));

    mockMvc
        .perform(
            post("/api/v1/admin/delivery/shipments/{id}/status", shipmentId2)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"IN_TRANSIT\",\"reason\":\"Tài xế đã xác nhận lấy phim tại nhà khách.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("IN_TRANSIT"));
  }

  @Test
  @DisplayName("P06-IT3 UC27 Trả phim bằng SHIPMENT (kèm địa chỉ override cho đơn SELF_DROP_OFF) tạo vận đơn RETURN_TO_PHOTOGRAPHER")
  void returnFilm_withShipmentMethod_createsReturnShipment() throws Exception {
    Long orderId = insertOrder("ORD-P06R-" + shortTag(), "READY_FOR_HANDOVER", "SELF_DROP_OFF");
    Long processId =
        jdbcTemplate.queryForObject("SELECT id FROM film_processes LIMIT 1", Long.class);
    Long formatId = jdbcTemplate.queryForObject("SELECT id FROM film_formats LIMIT 1", Long.class);
    Long serviceTypeId =
        jdbcTemplate.queryForObject("SELECT id FROM service_types LIMIT 1", Long.class);
    Long packageId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_packages (
              film_lab_id, package_name, service_type_id, film_process_id, film_format_id,
              price_vnd, turnaround_days, status
            ) VALUES (?, 'C41 35mm', ?, ?, ?, 100000, 5, 'ON_SALE')
            RETURNING id
            """,
            Long.class,
            labId,
            serviceTypeId,
            processId,
            formatId);
    jdbcTemplate.update(
        """
        INSERT INTO film_rolls (
          service_order_id, roll_sequence, film_stock_name_text, service_package_id,
          film_format_id, film_process_id, exposure_count, unit_price_vnd, status
        ) VALUES (?, 1, 'Kodak Gold 200', ?, ?, ?, 36, 100000, 'RECEIVED')
        """,
        orderId,
        packageId,
        formatId,
        processId);

    String returnJson =
        """
        {
          "keepNegativesAtLab": false,
          "note": "Đóng gói chống sốc gửi lại âm bản.",
          "returnMethod": "SHIPMENT",
          "returnAddressLine": "88 Hai Ba Trung",
          "returnDistrict": "Quan 1",
          "returnProvince": "TP Ho Chi Minh",
          "returnPhone": "0911223344"
        }
        """;

    mockMvc
        .perform(
            multipart("/api/v1/lab/orders/{id}/film-return", orderId)
                .file(
                    new MockMultipartFile(
                        "data",
                        "",
                        MediaType.APPLICATION_JSON_VALUE,
                        returnJson.getBytes(StandardCharsets.UTF_8)))
                .file(
                    new MockMultipartFile(
                        "photos", "return.jpg", MediaType.IMAGE_JPEG_VALUE, MINIMAL_JPEG))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DELIVERED"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT direction FROM shipments WHERE service_order_id = ?",
                String.class,
                orderId))
        .isEqualTo("RETURN_TO_PHOTOGRAPHER");
  }

  private Long insertOrder(String code, String status, String handoverMethod) {
    Instant now = Instant.now();
    boolean needsAddr = !"SELF_DROP_OFF".equals(handoverMethod);
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO service_orders (
          order_code, idempotency_key, photographer_account_id, film_lab_id,
          status, service_tier, film_handover_method, payment_method,
          customer_address_line, customer_district, customer_province, customer_phone,
          pickup_window_start_at, pickup_window_end_at,
          estimated_total_vnd, expected_return_at
        ) VALUES (?, ?, ?, ?, ?, 'STANDARD', ?, 'PAY_AT_LAB', ?, ?, ?, ?, ?, ?, 200000, ?)
        RETURNING id
        """,
        Long.class,
        code,
        UUID.randomUUID(),
        photographerId,
        labId,
        status,
        handoverMethod,
        needsAddr ? "12 Le Loi" : null,
        needsAddr ? "Quan 1" : null,
        needsAddr ? "TP Ho Chi Minh" : null,
        needsAddr ? "0901234567" : null,
        needsAddr ? Timestamp.from(now.plus(2, ChronoUnit.HOURS)) : null,
        needsAddr ? Timestamp.from(now.plus(4, ChronoUnit.HOURS)) : null,
        Timestamp.from(now.plus(3, ChronoUnit.DAYS)));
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

  private static String shortTag() {
    return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
  }
}
