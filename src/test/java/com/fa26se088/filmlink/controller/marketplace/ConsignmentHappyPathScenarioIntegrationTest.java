package com.fa26se088.filmlink.controller.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.PayoutGenerationJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kịch bản kiểm thử tích hợp đầu-cuối luồng Happy Path Ký gửi Thiết bị (WF-05 / DS-09: UC45–UC48,
 * UC61–UC64, BR-49–BR-55, P-01, P-03, P-04, P-06, P-12, P-25) trên PostgreSQL 18 thật, sử dụng chữ
 * ký HMAC-SHA512 chuẩn VNPay 2.1.0 và thông báo trong app thật (không mock NotificationService hay
 * PaymentGatewayClient).
 */
@SpringBootTest(
    properties = {
      "filmlink.payment.provider=vnpay",
      "filmlink.vnpay.tmn-code=TESTTMN1",
      "filmlink.vnpay.hash-secret=test-vnpay-hmac-key-for-wf05-scenario",
      "filmlink.vnpay.pay-url=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
      "filmlink.vnpay.return-url=http://localhost:8080/api/v1/payments/vnpay/return",
      "filmlink.vnpay.allowed-return-urls=http://localhost:3000/payments/vnpay-return,https://staging.filmlink.vn/payments/vnpay-return"
    })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsignmentHappyPathScenarioIntegrationTest {

  private static final String TEST_HMAC_KEY = "test-vnpay-hmac-key-for-wf05-scenario";
  private static final String FE_RETURN_URL = "http://localhost:3000/payments/vnpay-return";
  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private PayoutGenerationJob payoutGenerationJob;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private final List<Long> trackedAccountIds = new ArrayList<>();

  private UserAccount owner;
  private UserAccount seller;
  private UserAccount buyer;
  private UserAccount admin;
  private UserAccount outsider;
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
    owner = namedAccount(UserAccountRole.FILM_LAB_OWNER, "Tran Chu Lab B", "0901112233");
    seller = namedAccount(UserAccountRole.PHOTOGRAPHER, "Nguyen Nguoi Ban", "0912345678");
    buyer = namedAccount(UserAccountRole.PHOTOGRAPHER, "Le Nguoi Mua", "0987654321");
    admin = namedAccount(UserAccountRole.ADMIN, "Pham Quan Tri", "0909998877");
    outsider = namedAccount(UserAccountRole.PHOTOGRAPHER, "Hoang Nguoi Ngoai", "0933445566");

    labId = fixture.createLab(owner, "Lab Consignment DS09");
    labIds.add(labId);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String bookingIds = "SELECT id FROM consignment_bookings WHERE film_lab_id = " + id;
      String itemIds =
          "SELECT id FROM consignment_items WHERE consignment_booking_id IN (" + bookingIds + ")";
      String saleIds = "SELECT id FROM consignment_sales WHERE film_lab_id = " + id;
      String handoverIds =
          "SELECT id FROM consignment_handovers WHERE consignment_sale_id IN (" + saleIds + ")";

      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM consignment_item_photos WHERE consignment_item_id IN ("
                  + itemIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM consignment_handover_photos WHERE consignment_handover_id IN ("
                  + handoverIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate
          .queryForList(
              "SELECT p.receipt_blob_key FROM payouts p JOIN payout_items pi ON pi.payout_id = p.id"
                  + " WHERE pi.consignment_sale_id IN ("
                  + saleIds
                  + ") AND p.receipt_blob_key IS NOT NULL",
              String.class)
          .forEach(storageClient::delete);

      transactionTemplate.executeWithoutResult(
          tx -> {
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " DISABLE TRIGGER payment_gateway_events_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_handover_photos"
                    + " DISABLE TRIGGER consignment_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_handovers"
                    + " DISABLE TRIGGER consignment_handovers_append_only");
            jdbcTemplate.execute("ALTER TABLE price_offers DISABLE TRIGGER price_offers_immutable");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_price_agreements"
                    + " DISABLE TRIGGER consignment_price_agreements_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE reference_price_snapshots"
                    + " DISABLE TRIGGER reference_price_snapshots_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE condition_reports"
                    + " DISABLE TRIGGER condition_reports_lock_after_publish");
            jdbcTemplate.execute(
                "ALTER TABLE condition_report_checks"
                    + " DISABLE TRIGGER condition_report_checks_lock_after_publish");

            jdbcTemplate.update(
                "DELETE FROM payout_items WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update("DELETE FROM payouts WHERE film_lab_id = ?", id);
            jdbcTemplate.update("DELETE FROM payout_accounts WHERE film_lab_id = ?", id);
            if (seller != null) {
              jdbcTemplate.update(
                  "DELETE FROM payouts WHERE recipient_account_id = ?", seller.getId());
              jdbcTemplate.update(
                  "DELETE FROM payout_accounts WHERE user_account_id = ?", seller.getId());
            }
            jdbcTemplate.update(
                "DELETE FROM commissions WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM payment_gateway_events WHERE payment_id IN"
                    + " (SELECT id FROM payments WHERE consignment_sale_id IN ("
                    + saleIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM payments WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_handover_photos WHERE consignment_handover_id IN ("
                    + handoverIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_handovers WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM market_price_observations WHERE consignment_sale_id IN ("
                    + saleIds
                    + ")");
            jdbcTemplate.update("DELETE FROM consignment_sales WHERE film_lab_id = ?", id);
            jdbcTemplate.update("DELETE FROM consignment_listings WHERE film_lab_id = ?", id);
            jdbcTemplate.update(
                "DELETE FROM price_exception_reviews WHERE reference_snapshot_id IN"
                    + " (SELECT id FROM reference_price_snapshots WHERE consignment_item_id IN ("
                    + itemIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM consignment_price_agreements WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM price_offers WHERE consignment_item_id IN (" + itemIds + ")");
            jdbcTemplate.update(
                "DELETE FROM reference_price_snapshots WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM condition_report_checks WHERE condition_report_id IN"
                    + " (SELECT id FROM condition_reports WHERE consignment_item_id IN ("
                    + itemIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM condition_reports WHERE consignment_item_id IN (" + itemIds + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_item_photos WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_items WHERE consignment_booking_id IN ("
                    + bookingIds
                    + ")");
            jdbcTemplate.update("DELETE FROM consignment_bookings WHERE film_lab_id = ?", id);
            jdbcTemplate.update("DELETE FROM consignment_lab_settings WHERE film_lab_id = ?", id);

            jdbcTemplate.execute(
                "ALTER TABLE condition_report_checks"
                    + " ENABLE TRIGGER condition_report_checks_lock_after_publish");
            jdbcTemplate.execute(
                "ALTER TABLE condition_reports"
                    + " ENABLE TRIGGER condition_reports_lock_after_publish");
            jdbcTemplate.execute(
                "ALTER TABLE reference_price_snapshots"
                    + " ENABLE TRIGGER reference_price_snapshots_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_price_agreements"
                    + " ENABLE TRIGGER consignment_price_agreements_append_only");
            jdbcTemplate.execute("ALTER TABLE price_offers ENABLE TRIGGER price_offers_immutable");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_handovers"
                    + " ENABLE TRIGGER consignment_handovers_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE consignment_handover_photos"
                    + " ENABLE TRIGGER consignment_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE payment_gateway_events"
                    + " ENABLE TRIGGER payment_gateway_events_append_only");
          });
    }

    for (Long accountId : trackedAccountIds) {
      jdbcTemplate.update("DELETE FROM notifications WHERE user_account_id = ?", accountId);
    }
    trackedAccountIds.clear();
    labIds.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-WF05 DS-09 complete 12-stage consignment happy-path scenario across all actors, views,"
          + " real VNPay HMAC-SHA512, audit logs and in-app notifications")
  void tcWf05_complete12StageConsignmentHappyPathScenario() throws Exception {
    // =========================================================================
    // S01: Lab Owner bật nhận ký gửi (phí lab 10%, slot 30 phút, sức chứa 1)
    // =========================================================================
    mockMvc
        .perform(
            put("/api/v1/film-labs/me/consignment-settings")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "isAcceptingConsignments": true,
                      "consignmentFeeRate": 10.00,
                      "slotMinutes": 30,
                      "appointmentsPerSlot": 1
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.isAcceptingConsignments").value(true))
        .andExpect(jsonPath("$.consignmentFeeRate").value(10.0))
        .andExpect(jsonPath("$.slotMinutes").value(30))
        .andExpect(jsonPath("$.appointmentsPerSlot").value(1));

    // =========================================================================
    // S02: Seller khai báo tài khoản ngân hàng nhận tiền ký gửi
    // =========================================================================
    mockMvc
        .perform(
            put("/api/v1/me/payout-account")
                .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "bankName": "Techcombank",
                      "bankAccountNumber": "1903999888777",
                      "accountHolderName": "NGUYEN NGUOI BAN"
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.bankName").value("Techcombank"));

    // =========================================================================
    // S03: Guest xem danh sách khung giờ trống ngày mai của Lab (UC45)
    // =========================================================================
    LocalDate slotDate = LocalDate.now(VIETNAM_ZONE).plusDays(1);
    Instant slot10am = slotDate.atTime(LocalTime.of(10, 0)).atZone(VIETNAM_ZONE).toInstant();

    mockMvc
        .perform(
            get("/api/v1/public/film-labs/" + labId + "/consignment-slots")
                .param("date", slotDate.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(20)))
        .andExpect(jsonPath("$[4].bookedCount").value(0))
        .andExpect(jsonPath("$[4].available").value(true));

    // =========================================================================
    // S04: Seller đặt lịch hẹn lúc 10:00 (UC45, TC-SM13-01) -> BOOKED, AWAITING_DROP_OFF
    // =========================================================================
    String bookingJson =
        mockMvc
            .perform(
                post("/api/v1/consignments/bookings")
                    .header(HttpHeaders.AUTHORIZATION, bearer(seller))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "filmLabId": %d,
                          "slotStartAt": "%s",
                          "item": {
                            "itemType": "CAMERA_BODY",
                            "itemName": "Nikon FM2 Chrome Body",
                            "sellerDescription": "Thân máy cơ hoạt động hoàn hảo, đo sáng chuẩn xác, ngoại hình rất đẹp.",
                            "desiredPriceVnd": 3200000
                          }
                        }
                        """
                            .formatted(labId, slot10am)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("BOOKED"))
            .andExpect(jsonPath("$.item.status").value("AWAITING_DROP_OFF"))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    long bookingId = ((Number) JsonPath.read(bookingJson, "$.id")).longValue();
    long itemId = ((Number) JsonPath.read(bookingJson, "$.item.id")).longValue();

    // Slot 10:00 đã đầy (capacity = 1)
    mockMvc
        .perform(
            get("/api/v1/public/film-labs/" + labId + "/consignment-slots")
                .param("date", slotDate.toString()))
        .andExpect(jsonPath("$[4].bookedCount").value(1))
        .andExpect(jsonPath("$[4].available").value(false));

    // P-03 & P-04: Seller và Lab thấy lịch hẹn kèm tên Lab / tên Seller
    mockMvc
        .perform(
            get("/api/v1/consignments/bookings").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].labName").value("Lab Consignment DS09"))
        .andExpect(jsonPath("$.content[0].itemCount").value(1));

    mockMvc
        .perform(
            get("/api/v1/lab/consignments/bookings")
                .param("date", slotDate.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].sellerName").value("Nguyen Nguoi Ban"))
        .andExpect(jsonPath("$[0].itemName").value("Nikon FM2 Chrome Body"));

    // =========================================================================
    // S05: Lab check-in khi Seller mang máy đến quầy (UC46, TC-SM13-02)
    // =========================================================================
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/bookings/" + bookingId + "/check-in")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CHECKED_IN"))
        .andExpect(jsonPath("$.checkedInAt", notNullValue()))
        .andExpect(jsonPath("$.item.status").value("AWAITING_INSPECTION"));

    // =========================================================================
    // S06: Lab kiểm định thực tế và lập Condition Report (UC46, BR-51, TC-F20-01)
    // =========================================================================
    String reportPayload =
        """
        {
          "overallGrade": "B",
          "conclusion": "ACCEPTED",
          "checks": [
            {"checkCode": "SHUTTER", "result": "PASS"},
            {"checkCode": "LIGHT_METERING", "result": "PASS"},
            {"checkCode": "MIRROR", "result": "PASS"},
            {"checkCode": "BATTERY_COMPARTMENT", "result": "PASS"},
            {"checkCode": "LIGHT_SEALS", "result": "PASS"}
          ]
        }
        """;
    MockMultipartHttpServletRequestBuilder inspectReq =
        multipart("/api/v1/lab/consignments/items/" + itemId + "/condition-report")
            .file(
                new MockMultipartFile(
                    "data",
                    "",
                    MediaType.APPLICATION_JSON_VALUE,
                    reportPayload.getBytes(StandardCharsets.UTF_8)));
    for (int i = 0; i < 4; i++) {
      inspectReq.file(
          new MockMultipartFile("photos", "insp-" + i + ".jpg", "image/jpeg", sampleJpeg(10 + i)));
    }
    mockMvc
        .perform(inspectReq.header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.overallGrade").value("B"))
        .andExpect(jsonPath("$.conclusion").value("ACCEPTED"))
        .andExpect(jsonPath("$.checks", hasSize(5)))
        .andExpect(jsonPath("$.photos", hasSize(4)));

    // =========================================================================
    // S07: Lab gửi đề xuất giá lần đầu 3,000,000 VND (UC47, BR-52, TC-SM13-04)
    // =========================================================================
    String offerJson =
        mockMvc
            .perform(
                post("/api/v1/lab/consignments/items/" + itemId + "/offers")
                    .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "priceVnd": 3000000,
                          "justification": "Thân máy hạng B ngoại hình sáng đẹp, cơ tốc màn trập và đo sáng chuẩn xác."
                        }
                        """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.roundNumber").value(1))
            .andExpect(jsonPath("$.itemStatus").value("AWAITING_SELLER_CONFIRMATION"))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    long offerId = ((Number) JsonPath.read(offerJson, "$.id")).longValue();

    // Seller & Lab xem danh sách item thấy pendingOffer, sellerName, sellerPhone
    mockMvc
        .perform(
            get("/api/v1/consignments/items").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].pendingOffer.id").value(offerId))
        .andExpect(jsonPath("$.content[0].pendingOffer.priceVnd").value(3_000_000));

    mockMvc
        .perform(
            get("/api/v1/lab/consignments/items/" + itemId)
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sellerName").value("Nguyen Nguoi Ban"))
        .andExpect(jsonPath("$.sellerPhone").value("0912345678"))
        .andExpect(jsonPath("$.offers", hasSize(1)))
        .andExpect(jsonPath("$.conditionReport.overallGrade").value("B"));

    // =========================================================================
    // S08: Seller chấp nhận giá 3,000,000 VND (UC47, TC-SM13-07) -> READY_TO_LIST
    // =========================================================================
    mockMvc
        .perform(
            post("/api/v1/consignments/offers/" + offerId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.itemStatus").value("READY_TO_LIST"))
        .andExpect(jsonPath("$.agreedPriceVnd").value(3_000_000));

    // =========================================================================
    // S09: Lab xuất bản tin đăng & Guest duyệt/lọc công khai (UC48, UC61, TC-F21-01, TC-SM13-10)
    // =========================================================================
    String listingJson =
        mockMvc
            .perform(
                post("/api/v1/lab/consignments/items/" + itemId + "/listing")
                    .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "title": "Nikon FM2 Chrome Body kiểm định hạng B tại Lab DS09",
                          "description": "Thân máy Nikon FM2 cơ hoàn toàn, đã được kiểm định kỹ lưỡng 5 hạng mục kỹ thuật kèm 4 ảnh thực tế tại quầy Lab DS09.",
                          "isPickupAtLab": true,
                          "isDeliveryAvailable": false
                        }
                        """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("ON_SALE"))
            .andExpect(jsonPath("$.itemStatus").value("LISTED"))
            .andExpect(jsonPath("$.priceVnd").value(3_000_000))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    long listingId = ((Number) JsonPath.read(listingJson, "$.id")).longValue();

    // Lab items hiển thị listingId & listingStatus = ON_SALE (P-04)
    mockMvc
        .perform(
            get("/api/v1/lab/consignments/items").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].sellerName").value("Nguyen Nguoi Ban"))
        .andExpect(jsonPath("$.content[0].listingId").value(listingId))
        .andExpect(jsonPath("$.content[0].listingStatus").value("ON_SALE"));

    // Guest lọc công khai (P-25) và xem chi tiết kèm Condition Report công khai
    mockMvc
        .perform(
            get("/api/v1/public/consignment-listings")
                .param("filmLabId", String.valueOf(labId))
                .param("itemType", "CAMERA_BODY")
                .param("grade", "B")
                .param("minPriceVnd", "3000000")
                .param("maxPriceVnd", "3000000")
                .param("sort", "newest"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(listingId))
        .andExpect(jsonPath("$.content[0].thumbnailUrl", notNullValue()));

    mockMvc
        .perform(get("/api/v1/public/consignment-listings/" + listingId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ON_SALE"))
        .andExpect(jsonPath("$.conditionReport.overallGrade").value("B"))
        .andExpect(jsonPath("$.conditionReport.checks", hasSize(5)))
        .andExpect(jsonPath("$.conditionReport.photos", hasSize(4)));

    // =========================================================================
    // S10: Buyer mua ONLINE (returnUrl allowlist) + VNPay Return & IPN HMAC-SHA512 (UC62, UC30)
    // =========================================================================
    String encodedFeReturn = URLEncoder.encode(FE_RETURN_URL, StandardCharsets.US_ASCII);
    String purchaseJson =
        mockMvc
            .perform(
                post("/api/v1/consignment-listings/" + listingId + "/purchases")
                    .header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "idempotencyKey": "%s",
                          "paymentMethod": "ONLINE",
                          "handoverMethod": "PICKUP_AT_LAB",
                          "returnUrl": "%s"
                        }
                        """
                            .formatted(UUID.randomUUID(), FE_RETURN_URL)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("AWAITING_PAYMENT"))
            .andExpect(jsonPath("$.listingStatus").value("LOCKED"))
            .andExpect(
                jsonPath(
                    "$.paymentLink.paymentUrl",
                    startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?")))
            .andExpect(
                jsonPath("$.paymentLink.paymentUrl", containsString("vnp_Amount=300000000")))
            .andExpect(
                jsonPath(
                    "$.paymentLink.paymentUrl",
                    containsString("vnp_ReturnUrl=" + encodedFeReturn)))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    long saleId = ((Number) JsonPath.read(purchaseJson, "$.id")).longValue();
    String saleCode = JsonPath.read(purchaseJson, "$.saleCode");
    String txnRef = JsonPath.read(purchaseJson, "$.paymentLink.transactionCode");

    // Trình duyệt về /vnpay/return trước IPN: xác minh chữ ký, KHÔNG đổi trạng thái tiền (vẫn PENDING)
    mockMvc
        .perform(signedVnPayGet("/api/v1/payments/vnpay/return", txnRef, 3_000_000L, "00", "00"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.consignmentSaleId").value(saleId))
        .andExpect(jsonPath("$.paymentStatus").value("PENDING"));

    // VNPay gọi IPN lần 1 -> RspCode 00, payment SUCCEEDED, sale AWAITING_HANDOVER (TC-SM16-03)
    mockMvc
        .perform(signedVnPayGet("/api/v1/payments/vnpay/ipn", txnRef, 3_000_000L, "00", "00"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("00"));

    // VNPay gọi lặp lại cùng IPN lần 2 -> idempotent RspCode 02, không đổi trạng thái lần nữa
    mockMvc
        .perform(signedVnPayGet("/api/v1/payments/vnpay/ipn", txnRef, 3_000_000L, "00", "00"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.RspCode").value("02"));

    // P-12 & P-04: Buyer xem chi tiết giao dịch (kèm nested listing); Lab thấy buyerName; người ngoài -> 404
    mockMvc
        .perform(
            get("/api/v1/consignment-sales/" + saleId)
                .header(HttpHeaders.AUTHORIZATION, bearer(buyer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.saleCode").value(saleCode))
        .andExpect(jsonPath("$.status").value("AWAITING_HANDOVER"))
        .andExpect(jsonPath("$.listing.id").value(listingId))
        .andExpect(
            jsonPath("$.listing.title")
                .value("Nikon FM2 Chrome Body kiểm định hạng B tại Lab DS09"))
        .andExpect(jsonPath("$.listing.thumbnailUrl", notNullValue()))
        .andExpect(jsonPath("$.labName").value("Lab Consignment DS09"));

    mockMvc
        .perform(
            get("/api/v1/consignment-sales/" + saleId)
                .header(HttpHeaders.AUTHORIZATION, bearer(outsider)))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(
            get("/api/v1/lab/consignments/sales").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].saleCode").value(saleCode))
        .andExpect(jsonPath("$.content[0].buyerName").value("Le Nguoi Mua"))
        .andExpect(jsonPath("$.content[0].status").value("AWAITING_HANDOVER"));

    // =========================================================================
    // S11: Lab bàn giao thiết bị kèm mã nhận hàng + 2 ảnh bằng chứng (UC63, UC64, BR-54)
    // =========================================================================
    String handoverJson =
        """
        {"saleCode": "%s", "note": "Người mua đã kiểm tra ngoại hình và cơ tốc tại quầy."}
        """
            .formatted(saleCode);
    MockMultipartHttpServletRequestBuilder handoverReq =
        multipart("/api/v1/lab/consignments/sales/" + saleId + "/handover")
            .file(
                new MockMultipartFile(
                    "data",
                    "",
                    MediaType.APPLICATION_JSON_VALUE,
                    handoverJson.getBytes(StandardCharsets.UTF_8)))
            .file(new MockMultipartFile("photos", "hand-1.jpg", "image/jpeg", sampleJpeg(31)))
            .file(new MockMultipartFile("photos", "hand-2.jpg", "image/jpeg", sampleJpeg(32)));

    mockMvc
        .perform(handoverReq.header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.listingStatus").value("SOLD"))
        .andExpect(jsonPath("$.itemStatus").value("SOLD"))
        .andExpect(jsonPath("$.consignmentFeeVnd").value(300_000))
        .andExpect(jsonPath("$.commissionVnd").value(150_000))
        .andExpect(jsonPath("$.sellerPayoutVnd").value(2_550_000))
        .andExpect(jsonPath("$.handover.recipientCodeVerified").value(true))
        .andExpect(jsonPath("$.handover.photos", hasSize(2)));

    // Tin đã bán không còn xuất hiện trong danh sách ON_SALE công khai
    mockMvc
        .perform(
            get("/api/v1/public/consignment-listings")
                .param("filmLabId", String.valueOf(labId)))
        .andExpect(jsonPath("$.totalElements").value(0));

    // =========================================================================
    // S12: Sau hạn đổi trả 7 ngày -> Job sinh Payout PENDING (cả SELLER 85% và FILM_LAB 10%)
    //      -> Admin chuyển khoản & tải biên lai cho cả 2 đợt
    // =========================================================================
    mockMvc
        .perform(
            put("/api/v1/film-labs/me/payout-account")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "bankName": "Vietcombank",
                      "bankAccountNumber": "0071000888999",
                      "accountHolderName": "TRAN CHU LAB B"
                    }
                    """))
        .andExpect(status().isOk());

    jdbcTemplate.update(
        "UPDATE consignment_sales SET handed_over_at = ?, return_window_ends_at = ? WHERE id = ?",
        Timestamp.from(Instant.now().minus(Duration.ofDays(8))),
        Timestamp.from(Instant.now().minus(Duration.ofDays(1))),
        saleId);

    payoutGenerationJob.run();
    // Chạy lại job lần 2 để kiểm tra idempotent (uq_payout_items_sale_recipient)
    payoutGenerationJob.run();

    Long payoutCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM payout_items WHERE consignment_sale_id = ?", Long.class, saleId);
    assertThat(payoutCount).isEqualTo(2L);

    long payoutId =
        jdbcTemplate.queryForObject(
            "SELECT payout_id FROM payout_items WHERE consignment_sale_id = ? AND recipient_type = 'SELLER'",
            Long.class,
            saleId);
    long labPayoutId =
        jdbcTemplate.queryForObject(
            "SELECT payout_id FROM payout_items WHERE consignment_sale_id = ? AND recipient_type = 'FILM_LAB'",
            Long.class,
            saleId);

    mockMvc
        .perform(get("/api/v1/me/payouts").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(payoutId))
        .andExpect(jsonPath("$.content[0].status").value("PENDING"))
        .andExpect(jsonPath("$.content[0].amountVnd").value(2_550_000));

    // Lab Owner thấy payout phí ký gửi 10% (300,000 VND) ở trạng thái PENDING
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/payouts").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(labPayoutId))
        .andExpect(jsonPath("$.content[0].status").value("PENDING"))
        .andExpect(jsonPath("$.content[0].amountVnd").value(300_000));

    // Admin ghi nhận đã chuyển khoản giải ngân kèm biên lai cho Seller và Lab (BR-31, BR-54)
    mockMvc
        .perform(
            multipart("/api/v1/admin/payouts/" + payoutId + "/paid")
                .file(new MockMultipartFile("receipt", "unc.jpg", "image/jpeg", sampleJpeg(77)))
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"))
        .andExpect(jsonPath("$.receiptBlobKey", notNullValue()))
        .andExpect(jsonPath("$.receiptUrl", notNullValue()));

    mockMvc
        .perform(
            multipart("/api/v1/admin/payouts/" + labPayoutId + "/paid")
                .file(new MockMultipartFile("receipt", "unc-lab.jpg", "image/jpeg", sampleJpeg(78)))
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"))
        .andExpect(jsonPath("$.amountVnd").value(300_000));

    mockMvc
        .perform(get("/api/v1/me/payouts").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(jsonPath("$.content[0].status").value("PAID"));
    mockMvc
        .perform(
            get("/api/v1/film-labs/me/payouts").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(jsonPath("$.content[0].status").value("PAID"));
    mockMvc
        .perform(
            get("/api/v1/consignments/sales").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.content[0].payoutStatus").value("PAID"));

    // =========================================================================
    // Kiểm tra thông báo trong app thật (P-01) và nhật ký kiểm toán (BR-32)
    // =========================================================================
    // Seller nhận đủ 6 thông báo dọc luồng: kiểm định, đề xuất giá, đăng tin, khách thanh toán,
    // đã bàn giao, và đã giải ngân payout (PAYMENT).
    mockMvc
        .perform(
            get("/api/v1/notifications/unread-count")
                .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(6));

    String sellerNotificationsJson =
        mockMvc
            .perform(
                get("/api/v1/notifications").header(HttpHeaders.AUTHORIZATION, bearer(seller)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(6))
            .andExpect(jsonPath("$.content[0].type").value("PAYMENT"))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    long latestNotifId =
        ((Number) JsonPath.read(sellerNotificationsJson, "$.content[0].id")).longValue();

    mockMvc
        .perform(
            patch("/api/v1/notifications/" + latestNotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.read").value(true));

    mockMvc
        .perform(
            patch("/api/v1/notifications/read-all")
                .header(HttpHeaders.AUTHORIZATION, bearer(seller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updated").value(5));

    // Lab Owner nhận đủ 3 thông báo: lịch hẹn mới, người bán chốt giá, đơn mua đã thanh toán
    mockMvc
        .perform(
            get("/api/v1/notifications/unread-count")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count", greaterThanOrEqualTo(3)));

    // Kiểm tra audit_logs đã ghi đủ các hành động nhạy cảm của luồng
    Map<String, Long> auditCounts =
        jdbcTemplate
            .queryForList(
                """
                SELECT action, COUNT(*) AS cnt
                FROM audit_logs
                WHERE (target_type = 'CONSIGNMENT_LAB_SETTINGS' AND target_id = ?)
                   OR (target_type = 'CONSIGNMENT_BOOKING' AND target_id = ?)
                   OR (target_type = 'PRICE_OFFER' AND target_id = ?)
                   OR (target_type = 'CONSIGNMENT_LISTING' AND target_id = ?)
                   OR (target_type = 'CONSIGNMENT_SALE' AND target_id = ?)
                   OR (target_type = 'PAYOUT' AND target_id = ?)
                GROUP BY action
                """,
                labId,
                bookingId,
                offerId,
                listingId,
                saleId,
                payoutId)
            .stream()
            .collect(
                Collectors.toMap(
                    row -> (String) row.get("action"),
                    row -> ((Number) row.get("cnt")).longValue()));

    assertThat(auditCounts)
        .containsKeys(
            "CONSIGNMENT_SETTINGS_UPDATED",
            "CONSIGNMENT_BOOKING_CREATED",
            "CONSIGNMENT_BOOKING_CHECKED_IN",
            "CONSIGNMENT_OFFER_CREATED",
            "CONSIGNMENT_OFFER_ACCEPTED",
            "CONSIGNMENT_LISTING_PUBLISHED",
            "CONSIGNMENT_SALE_CREATED",
            "CONSIGNMENT_SALE_PAID",
            "CONSIGNMENT_SALE_COMPLETED",
            "PAYOUT_CREATED",
            "PAYOUT_EXECUTED");
  }

  private UserAccount namedAccount(UserAccountRole role, String fullName, String phone) {
    UserAccount account = fixture.createAccount(role);
    account.setFullName(fullName);
    account.setPhoneNumber(phone);
    UserAccount saved = userAccountRepository.save(account);
    trackedAccountIds.add(saved.getId());
    return saved;
  }

  private MockHttpServletRequestBuilder signedVnPayGet(
      String path,
      String txnRef,
      long amountVnd,
      String responseCode,
      String transactionStatus) {
    SortedMap<String, String> params = new TreeMap<>();
    params.put("vnp_Amount", String.valueOf(amountVnd * 100L));
    params.put("vnp_BankCode", "NCB");
    params.put("vnp_Command", "pay");
    params.put("vnp_CurrCode", "VND");
    params.put("vnp_OrderInfo", "Thanh toan mua thiet bi ky gui FilmLink");
    params.put("vnp_PayDate", "20261204103000");
    params.put("vnp_ResponseCode", responseCode);
    params.put("vnp_TmnCode", "TESTTMN1");
    params.put("vnp_TransactionNo", "VNPSALE" + txnRef.substring(Math.max(0, txnRef.length() - 6)));
    params.put("vnp_TransactionStatus", transactionStatus);
    params.put("vnp_TxnRef", txnRef);
    params.put("vnp_Version", "2.1.0");

    String queryToSign =
        params.entrySet().stream()
            .map(
                e ->
                    URLEncoder.encode(e.getKey(), StandardCharsets.US_ASCII)
                        + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.US_ASCII))
            .collect(Collectors.joining("&"));
    String hash = hmacSha512(queryToSign);

    MockHttpServletRequestBuilder builder = get(path);
    params.forEach(builder::param);
    builder.param("vnp_SecureHash", hash);
    return builder;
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

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private static byte[] sampleJpeg(int seed) throws IOException {
    BufferedImage image = new BufferedImage(12, 12, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, seed * 1000);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }
}
