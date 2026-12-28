package com.fa26se088.filmlink.controller.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.ConsignmentExpiryJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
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
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P10 · UC65 Hết hạn ký gửi (Ngày 45 / Ngày 60 / Lựa chọn 7 ngày). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsignmentExpiryIntegrationTest {

  private static final String VALID_DESC =
      "Máy ảnh film cơ học đã được kiểm định kỹ tại phòng lab, đo sáng chuẩn và hoạt động ổn định.";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ConsignmentExpiryJob consignmentExpiryJob;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long labOwnerId;
  private Long sellerId;
  private Long otherSellerId;
  private Long labId;
  private Long bookingId;
  private Long itemId;
  private Long reportId;
  private Long listingId;

  private String labToken;
  private String sellerToken;
  private String otherSellerToken;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    String labEmail = "p10-lab-" + tag + "@test.com";
    String sellerEmail = "p10-seller-" + tag + "@test.com";
    String otherEmail = "p10-other-" + tag + "@test.com";

    labOwnerId = createUser(labEmail, "Lab P10", UserAccountRole.FILM_LAB_OWNER);
    sellerId = createUser(sellerEmail, "Seller P10", UserAccountRole.PHOTOGRAPHER);
    otherSellerId = createUser(otherEmail, "Other Seller P10", UserAccountRole.PHOTOGRAPHER);

    labToken = jwtTokenProvider.generateAccessToken(labOwnerId, labEmail, UserAccountRole.FILM_LAB_OWNER);
    sellerToken =
        jwtTokenProvider.generateAccessToken(sellerId, sellerEmail, UserAccountRole.PHOTOGRAPHER);
    otherSellerToken =
        jwtTokenProvider.generateAccessToken(
            otherSellerId, otherEmail, UserAccountRole.PHOTOGRAPHER);

    labId = insertLab(labOwnerId, "Lab P10 " + tag);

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
            "CBK-P10-" + tag,
            sellerId,
            labId,
            Timestamp.from(now.minus(65, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(65, ChronoUnit.DAYS).plus(1, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(65, ChronoUnit.DAYS)));

    itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items (
              consignment_booking_id, item_type, item_name, seller_description,
              desired_price_vnd, status, agreed_price_vnd, price_agreed_at
            ) VALUES (?, 'CAMERA_BODY', 'Nikon FM2n', ?, 8500000, 'LISTED', 8000000, ?)
            RETURNING id
            """,
            Long.class,
            bookingId,
            VALID_DESC,
            Timestamp.from(now.minus(60, ChronoUnit.DAYS)));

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
            Timestamp.from(now.minus(60, ChronoUnit.DAYS)));

    listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings (
              consignment_item_id, film_lab_id, title, description, price_vnd,
              is_pickup_at_lab, is_delivery_available, status,
              consignment_started_at, expires_at, extension_count, published_at, version
            ) VALUES (?, ?, 'Nikon FM2n Silver Fullbox', ?, 8000000,
              true, false, 'ON_SALE', ?, ?, 0, ?, 0)
            RETURNING id
            """,
            Long.class,
            itemId,
            labId,
            VALID_DESC,
            Timestamp.from(now.minus(46, ChronoUnit.DAYS)),
            Timestamp.from(now.plus(14, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(46, ChronoUnit.DAYS)));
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
  @DisplayName("P10-01 Day 45 reminder sent once, idempotent on second run")
  void day45ReminderSentOnce() {
    consignmentExpiryJob.run();
    Timestamp firstReminder =
        jdbcTemplate.queryForObject(
            "SELECT reminder_sent_at FROM consignment_listings WHERE id = ?",
            Timestamp.class,
            listingId);
    assertThat(firstReminder).isNotNull();

    Integer notifCount1 =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM notifications WHERE user_account_id = ?",
            Integer.class,
            sellerId);
    assertThat(notifCount1).isEqualTo(1);

    consignmentExpiryJob.run();
    Integer notifCount2 =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM notifications WHERE user_account_id = ?",
            Integer.class,
            sellerId);
    assertThat(notifCount2).isEqualTo(1);
  }

  @Test
  @DisplayName("P10-02 Day 60 opens 7-day window and EXTEND adds 30 days & clears flags")
  void day60AndExtend() throws Exception {
    Instant now = Instant.now();
    jdbcTemplate.update(
        "UPDATE consignment_listings SET expires_at = ?, reminder_sent_at = ? WHERE id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
        Timestamp.from(now.minus(15, ChronoUnit.DAYS)),
        listingId);

    consignmentExpiryJob.run();

    Timestamp dueAt =
        jdbcTemplate.queryForObject(
            "SELECT expiry_response_due_at FROM consignment_listings WHERE id = ?",
            Timestamp.class,
            listingId);
    assertThat(dueAt).isNotNull();

    // Non-owner returns 404
    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/expiry-choice", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherSellerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"EXTEND\"}"))
        .andExpect(status().isNotFound());

    // Seller chooses EXTEND
    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/expiry-choice", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"EXTEND\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ON_SALE"));

    Integer extCount =
        jdbcTemplate.queryForObject(
            "SELECT extension_count FROM consignment_listings WHERE id = ?",
            Integer.class,
            listingId);
    Timestamp clearedDue =
        jdbcTemplate.queryForObject(
            "SELECT expiry_response_due_at FROM consignment_listings WHERE id = ?",
            Timestamp.class,
            listingId);
    Timestamp clearedReminder =
        jdbcTemplate.queryForObject(
            "SELECT reminder_sent_at FROM consignment_listings WHERE id = ?",
            Timestamp.class,
            listingId);
    assertThat(extCount).isEqualTo(1);
    assertThat(clearedDue).isNull();
    assertThat(clearedReminder).isNull();
  }

  @Test
  @DisplayName("P10-03 REDUCE_PRICE creates EXPIRY_REDUCTION offer and Lab accept applies price + 30d")
  void reducePriceAndLabAccept() throws Exception {
    Instant now = Instant.now();
    jdbcTemplate.update(
        "UPDATE consignment_listings SET expires_at = ?, expiry_response_due_at = ? WHERE id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
        Timestamp.from(now.plus(6, ChronoUnit.DAYS)),
        listingId);

    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/expiry-choice", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"REDUCE_PRICE\",\"newPriceVnd\":7200000}"))
        .andExpect(status().isOk());

    Long offerId =
        jdbcTemplate.queryForObject(
            """
            SELECT id FROM price_offers
            WHERE consignment_item_id = ? AND purpose = 'EXPIRY_REDUCTION' AND status = 'PENDING'
            """,
            Long.class,
            itemId);
    assertThat(offerId).isNotNull();

    // Lab accepts EXPIRY_REDUCTION offer
    mockMvc
        .perform(
            post("/api/v1/lab/consignments/offers/{id}/accept", offerId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + labToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.priceVnd").value(7200000));

    Long newPrice =
        jdbcTemplate.queryForObject(
            "SELECT price_vnd FROM consignment_listings WHERE id = ?", Long.class, listingId);
    Integer extCount =
        jdbcTemplate.queryForObject(
            "SELECT extension_count FROM consignment_listings WHERE id = ?",
            Integer.class,
            listingId);
    assertThat(newPrice).isEqualTo(7200000L);
    assertThat(extCount).isEqualTo(1);
  }

  @Test
  @DisplayName("P10-04 TAKE_BACK hides listing and moves item to AWAITING_COLLECTION")
  void takeBackChoice() throws Exception {
    Instant now = Instant.now();
    jdbcTemplate.update(
        "UPDATE consignment_listings SET expires_at = ?, expiry_response_due_at = ? WHERE id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
        Timestamp.from(now.plus(5, ChronoUnit.DAYS)),
        listingId);

    mockMvc
        .perform(
            post("/api/v1/consignments/listings/{id}/expiry-choice", listingId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"choice\":\"TAKE_BACK\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    String itemStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_items WHERE id = ?", String.class, itemId);
    assertThat(itemStatus).isEqualTo("AWAITING_COLLECTION");
  }

  @Test
  @DisplayName("P10-05 Day 67 past response due auto-hides with 'Hết hạn ký gửi' & skips LOCKED/SOLD")
  void day67AutoHideAndSkipLocked() {
    Instant now = Instant.now();
    jdbcTemplate.update(
        "UPDATE consignment_listings SET expires_at = ?, expiry_response_due_at = ? WHERE id = ?",
        Timestamp.from(now.minus(8, ChronoUnit.DAYS)),
        Timestamp.from(now.minus(1, ChronoUnit.HOURS)),
        listingId);

    // First verify LOCKED is skipped
    jdbcTemplate.update("UPDATE consignment_listings SET status = 'LOCKED' WHERE id = ?", listingId);
    consignmentExpiryJob.run();
    String lockedStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_listings WHERE id = ?", String.class, listingId);
    assertThat(lockedStatus).isEqualTo("LOCKED");

    // Now set back to ON_SALE and verify auto-hide
    jdbcTemplate.update("UPDATE consignment_listings SET status = 'ON_SALE' WHERE id = ?", listingId);
    consignmentExpiryJob.run();

    String statusAfter =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_listings WHERE id = ?", String.class, listingId);
    String hiddenReason =
        jdbcTemplate.queryForObject(
            "SELECT hidden_reason FROM consignment_listings WHERE id = ?", String.class, listingId);
    String itemStatus =
        jdbcTemplate.queryForObject(
            "SELECT status FROM consignment_items WHERE id = ?", String.class, itemId);

    assertThat(statusAfter).isEqualTo("HIDDEN");
    assertThat(hiddenReason).isEqualTo("Hết hạn ký gửi");
    assertThat(itemStatus).isEqualTo("AWAITING_COLLECTION");
  }

  private Long createUser(String email, String fullName, UserAccountRole role) {
    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash("$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha");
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
            "AP10-" + UUID.randomUUID().toString().substring(0, 10),
            name,
            String.valueOf(
                java.util.concurrent.ThreadLocalRandom.current()
                    .nextLong(1_000_000_000L, 9_999_999_999L)));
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
