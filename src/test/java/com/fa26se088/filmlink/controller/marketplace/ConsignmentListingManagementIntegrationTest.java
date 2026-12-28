package com.fa26se088.filmlink.controller.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P04 · UC48 Quản lý tin đăng ký gửi của Film Lab và kiểm duyệt (UH-32). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsignmentListingManagementIntegrationTest {

  private static final String VALID_DESC =
      "Máy ảnh film cơ học đã được kiểm định kỹ tại phòng lab, đo sáng chuẩn và hoạt động ổn định.";
  private static final String VALID_JUSTIFICATION =
      "Giảm giá theo mặt bằng thị trường hiện tại để tiếp cận nhiều người mua hơn.";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long labOwnerId;
  private Long otherLabOwnerId;
  private Long sellerId;
  private Long reporterId;
  private Long moderatorId;
  private Long labId;
  private Long otherLabId;
  private Long bookingId;
  private Long itemId;
  private Long reportId;
  private Long listingId;

  private String labToken;
  private String otherLabToken;
  private String sellerToken;
  private String reporterToken;
  private String moderatorToken;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    String labEmail = "p04-lab-" + tag + "@test.com";
    String otherLabEmail = "p04-lab2-" + tag + "@test.com";
    String sellerEmail = "p04-seller-" + tag + "@test.com";
    String reporterEmail = "p04-rep-" + tag + "@test.com";
    String modEmail = "p04-mod-" + tag + "@test.com";

    labOwnerId = createUser(labEmail, "Lab P04", UserAccountRole.FILM_LAB_OWNER);
    otherLabOwnerId = createUser(otherLabEmail, "Other Lab P04", UserAccountRole.FILM_LAB_OWNER);
    sellerId = createUser(sellerEmail, "Seller P04", UserAccountRole.PHOTOGRAPHER);
    reporterId = createUser(reporterEmail, "Reporter P04", UserAccountRole.PHOTOGRAPHER);
    moderatorId = createUser(modEmail, "Mod P04", UserAccountRole.MODERATOR);

    labToken = jwtTokenProvider.generateAccessToken(labOwnerId, labEmail, UserAccountRole.FILM_LAB_OWNER);
    otherLabToken =
        jwtTokenProvider.generateAccessToken(
            otherLabOwnerId, otherLabEmail, UserAccountRole.FILM_LAB_OWNER);
    sellerToken =
        jwtTokenProvider.generateAccessToken(sellerId, sellerEmail, UserAccountRole.PHOTOGRAPHER);
    reporterToken =
        jwtTokenProvider.generateAccessToken(
            reporterId, reporterEmail, UserAccountRole.PHOTOGRAPHER);
    moderatorToken =
        jwtTokenProvider.generateAccessToken(moderatorId, modEmail, UserAccountRole.MODERATOR);

    labId = insertLab(labOwnerId, "Lab P04 " + tag);
    otherLabId = insertLab(otherLabOwnerId, "Other Lab P04 " + tag);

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
            "CBK-P04-" + tag,
            sellerId,
            labId,
            Timestamp.from(now.minus(2, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(2, ChronoUnit.HOURS)));

    itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items (
              consignment_booking_id, item_type, item_name, seller_description,
              desired_price_vnd, status, agreed_price_vnd, price_agreed_at
            ) VALUES (?, 'CAMERA_BODY', 'Nikon FM2n Chrome', ?, 8500000, 'LISTED', 8000000, ?)
            RETURNING id
            """,
            Long.class,
            bookingId,
            VALID_DESC,
            Timestamp.from(now.minus(1, ChronoUnit.HOURS)));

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
            Timestamp.from(now.minus(1, ChronoUnit.HOURS)));

    listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings (
              consignment_item_id, film_lab_id, title, description, price_vnd,
              is_pickup_at_lab, is_delivery_available, status,
              consignment_started_at, expires_at, published_at
            ) VALUES (?, ?, 'Nikon FM2n Chrome dep 98%', ?, 8000000, true, false, 'ON_SALE', ?, ?, ?)
            RETURNING id
            """,
            Long.class,
            itemId,
            labId,
            VALID_DESC,
            Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
            Timestamp.from(now.plus(59, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(1, ChronoUnit.HOURS)));
  }

  @AfterEach
  void tearDown() {
    jdbcTemplate.update(
        "DELETE FROM content_reports WHERE target_type = 'CONSIGNMENT_LISTING' AND target_id = ?",
        listingId);
    jdbcTemplate.update(
        "UPDATE consignment_listings SET status = 'HIDDEN', hidden_reason = 'cleanup' WHERE id = ?",
        listingId);
    jdbcTemplate.update(
        "UPDATE consignment_items SET status = 'CANCELLED', closing_reason = 'WITHDRAWN_BY_SELLER'"
            + " WHERE id = ?",
        itemId);
  }

  @Test
  @DisplayName("P04-01 Lab liệt kê, sửa tin đăng, lỗi version 409, lab khác 404, cả 2 handover false 400, LOCKED 409")
  void listAndUpdateListing_validationsAndLocks() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/lab/consignments/listings?status=ON_SALE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(listingId))
        .andExpect(jsonPath("$.content[0].version").value(0));

    String updateBody =
        """
        {
          "title": "Nikon FM2n Chrome ban dep kem bao da",
          "description": "%s",
          "isPickupAtLab": true,
          "isDeliveryAvailable": true,
          "version": 0
        }
        """
            .formatted(VALID_DESC);

    mockMvc
        .perform(
            put("/api/v1/lab/consignments/listings/{id}", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Nikon FM2n Chrome ban dep kem bao da"))
        .andExpect(jsonPath("$.isDeliveryAvailable").value(true))
        .andExpect(jsonPath("$.version").value(1));

    // Stale version -> 409 LISTING_VERSION_CONFLICT
    mockMvc
        .perform(
            put("/api/v1/lab/consignments/listings/{id}", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("LISTING_VERSION_CONFLICT"));

    // Other lab -> 404
    mockMvc
        .perform(
            put("/api/v1/lab/consignments/listings/{id}", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherLabToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody.replace("\"version\": 0", "\"version\": 1")))
        .andExpect(status().isNotFound());

    // Both handover flags false -> 400
    String bothFalseBody =
        """
        {
          "title": "Nikon FM2n Chrome ban dep kem bao da",
          "description": "%s",
          "isPickupAtLab": false,
          "isDeliveryAvailable": false,
          "version": 1
        }
        """
            .formatted(VALID_DESC);
    mockMvc
        .perform(
            put("/api/v1/lab/consignments/listings/{id}", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(bothFalseBody))
        .andExpect(status().isBadRequest());

    // LOCKED -> 409 LISTING_LOCKED
    jdbcTemplate.update(
        "UPDATE consignment_listings SET status = 'LOCKED' WHERE id = ?", listingId);
    mockMvc
        .perform(
            put("/api/v1/lab/consignments/listings/{id}", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody.replace("\"version\": 0", "\"version\": 1")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("LISTING_LOCKED"));
  }

  @Test
  @DisplayName("P04-02 Đề xuất giảm giá: thiếu justification 400, reject giữ giá, accept cập nhật giá, vòng 4 bị chặn")
  void priceReduction_proposeRejectAcceptAndMaxRounds() throws Exception {
    // Missing justification -> 400
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/listings/{id}/price-reduction", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newPriceVnd\": 7500000}"))
        .andExpect(status().isBadRequest());

    // Round 1 -> Seller rejects -> price remains 8,000,000
    proposeReduction(7_500_000L).andExpect(status().isCreated()).andExpect(jsonPath("$.roundNumber").value(1));
    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/price-reduction/reject", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Chưa muốn giảm giá thêm lúc này.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT price_vnd FROM consignment_listings WHERE id = ?", Long.class, listingId))
        .isEqualTo(8_000_000L);

    // Round 2 -> Seller accepts -> price becomes 7,200,000
    proposeReduction(7_200_000L).andExpect(status().isCreated()).andExpect(jsonPath("$.roundNumber").value(2));
    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/price-reduction/accept", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT price_vnd FROM consignment_listings WHERE id = ?", Long.class, listingId))
        .isEqualTo(7_200_000L);

    // Round 3 -> Seller rejects
    proposeReduction(6_800_000L).andExpect(status().isCreated()).andExpect(jsonPath("$.roundNumber").value(3));
    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/price-reduction/reject", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken))
        .andExpect(status().isOk());

    // Round 4 -> CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED
    proposeReduction(6_500_000L)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED"));
  }

  @Test
  @DisplayName("P04-03 Lab ẩn (thu hồi offer đang chờ), mở lại, và gỡ tin đăng -> REMOVED + AWAITING_COLLECTION")
  void hideUnhideRemoveListing() throws Exception {
    proposeReduction(7_500_000L).andExpect(status().isCreated());

    mockMvc
        .perform(
            post("/api/v1/lab/consignments/listings/{id}/hide", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Tạm ẩn để kiểm tra lại màn trập trước khi bán tiếp.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    String offerStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM price_offers WHERE consignment_item_id = ? AND purpose = 'PRICE_REDUCTION'",
            String.class,
            itemId);
    assertThat(offerStatus).isEqualTo("WITHDRAWN");

    mockMvc
        .perform(
            post("/api/v1/lab/consignments/listings/{id}/unhide", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ON_SALE"));

    mockMvc
        .perform(
            post("/api/v1/lab/consignments/listings/{id}/remove", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Người bán yêu cầu ngừng ký gửi để lấy lại máy.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REMOVED"))
        .andExpect(jsonPath("$.itemStatus").value("AWAITING_COLLECTION"));
  }

  @Test
  @DisplayName("P04-04 UH-32 Báo cáo CONSIGNMENT_LISTING -> Moderator REMOVE -> listing REMOVED + item AWAITING_COLLECTION")
  void contentReportAndModeratorRemoveListing() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/content-reports")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reporterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "targetType": "CONSIGNMENT_LISTING",
                      "targetId": %d,
                      "violationType": "FRAUD",
                      "description": "Mô tả tình trạng ống kính không đúng thực tế."
                    }
                    """
                        .formatted(listingId)))
        .andExpect(status().isCreated());

    MvcResult detailRes =
        mockMvc
            .perform(
                get("/api/v1/moderation/targets/CONSIGNMENT_LISTING/{id}", listingId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + moderatorToken))
            .andExpect(status().isOk())
            .andReturn();
    String revision =
        JsonPath.read(detailRes.getResponse().getContentAsString(), "$.contentRevision");

    mockMvc
        .perform(
            post("/api/v1/moderation/targets/CONSIGNMENT_LISTING/{id}/decisions", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + moderatorToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "decision": "REMOVE",
                      "authorSanction": "NONE",
                      "reason": "Tin đăng mô tả sai sự thật về tình trạng thiết bị.",
                      "contentRevision": "%s"
                    }
                    """
                        .formatted(revision)))
        .andExpect(status().isCreated());

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM consignment_listings WHERE id = ?", String.class, listingId))
        .isEqualTo("REMOVED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT status FROM consignment_items WHERE id = ?", String.class, itemId))
        .isEqualTo("AWAITING_COLLECTION");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT closing_reason FROM consignment_items WHERE id = ?", String.class, itemId))
        .isEqualTo("REMOVED_BY_MODERATOR");
  }

  private org.springframework.test.web.servlet.ResultActions proposeReduction(long priceVnd)
      throws Exception {
    return mockMvc.perform(
        post("/api/v1/lab/consignments/listings/{id}/price-reduction", listingId)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {
                  "newPriceVnd": %d,
                  "justification": "%s"
                }
                """
                    .formatted(priceVnd, VALID_JUSTIFICATION)));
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

  private Long insertLab(Long ownerId, String name) {
    Long appId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications (
              application_code, lab_name, tax_code, address_line, district, province,
              contact_email, contact_phone, status, reviewed_at
            ) VALUES (?, ?, ?, '123 Le Loi', 'Quan 1', 'TP Ho Chi Minh', 'lab@test.com', '0901234567', 'APPROVED', now())
            RETURNING id
            """,
            Long.class,
            "AP4-" + UUID.randomUUID().toString().substring(0, 10),
            name,
            String.valueOf(java.util.concurrent.ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L)));
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO film_labs (
          owner_account_id, lab_registration_application_id, lab_name, address_line, district, province,
          contact_email, contact_phone, is_accepting_orders
        ) VALUES (?, ?, ?, '123 Le Loi', 'Quan 1', 'TP Ho Chi Minh', 'lab@test.com', '0901234567', true)
        RETURNING id
        """,
        Long.class,
        ownerId,
        appId,
        name);
  }
}
