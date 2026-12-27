package com.fa26se088.filmlink.service.marketplace.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Kiểm thử tích hợp cho các ràng buộc CHECK và trigger PostgreSQL của Wave 1. */
@SpringBootTest
@ActiveProfiles("test")
class Wave1SchemaHardeningIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private PasswordEncoder passwordEncoder;

  private String suffix;
  private Long labOwnerId;
  private Long sellerId;
  private Long buyerId;
  private Long labId;

  @BeforeEach
  void setUp() {
    suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    Long adminId = saveAccount("admin.w1s." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.ADMIN);
    labOwnerId = saveAccount("owner.w1s." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.FILM_LAB_OWNER);
    sellerId = saveAccount("seller.w1s." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.PHOTOGRAPHER);
    buyerId = saveAccount("buyer.w1s." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.PHOTOGRAPHER);

    Long appId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications
              (application_code, lab_name, tax_code, address_line, district, province,
               contact_email, contact_phone, status, reviewed_by_account_id, reviewed_at)
            VALUES (?, ?, '0101234568', '1 Le Loi', 'Quan 1', 'TP HCM',
                    'labw1s@test.vn', '0901234568', 'APPROVED', ?, now())
            RETURNING id
            """,
            Long.class,
            "APPW1S-" + suffix,
            "Lab W1S " + suffix,
            adminId);

    labId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO film_labs
              (owner_account_id, lab_registration_application_id, lab_name,
               address_line, district, province, contact_email, contact_phone)
            VALUES (?, ?, ?, '1 Le Loi', 'Quan 1', 'TP HCM', 'labw1s@test.vn', '0901234568')
            RETURNING id
            """,
            Long.class,
            labOwnerId,
            appId,
            "Lab W1S " + suffix);
  }

  @Test
  @DisplayName("TC-DB-01 consignment_price_agreements blocks UPDATE/DELETE and enforces unique price_offer_id")
  void tcDb01_priceAgreements_appendOnlyAndUniqueOffer() {
    Long itemId = insertItem("READY_TO_LIST", "ACCESSORY");
    Long offerId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO price_offers
              (consignment_item_id, purpose, round_number, offered_by_party, offered_by_account_id,
               price_vnd, justification, status, response_due_at, responded_at)
            VALUES (?, 'INITIAL', 1, 'LAB', ?, 2500000, 'Gia hop ly theo tinh trang thiet bi',
                    'ACCEPTED', now() + interval '3 days', now())
            RETURNING id
            """,
            Long.class,
            itemId,
            labOwnerId);

    Long agreementId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_price_agreements
              (consignment_item_id, price_offer_id, version_number, agreed_price_vnd,
               agreed_by_lab_account_id, agreed_by_seller_account_id, agreed_at)
            VALUES (?, ?, 1, 2500000, ?, ?, now())
            RETURNING id
            """,
            Long.class,
            itemId,
            offerId,
            labOwnerId,
            sellerId);

    assertThat(agreementId).isNotNull();

    // UPDATE rejected by trg_append_only
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE consignment_price_agreements SET agreed_price_vnd = 2400000 WHERE id = ?",
                    agreementId))
        .isInstanceOf(DataAccessException.class);

    // DELETE rejected by trg_append_only
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "DELETE FROM consignment_price_agreements WHERE id = ?", agreementId))
        .isInstanceOf(DataAccessException.class);

    // Duplicate price_offer_id rejected by uq_cpa_price_offer
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO consignment_price_agreements
                      (consignment_item_id, price_offer_id, version_number, agreed_price_vnd,
                       agreed_by_lab_account_id, agreed_by_seller_account_id, agreed_at)
                    VALUES (?, ?, 2, 2500000, ?, ?, now())
                    """,
                    itemId,
                    offerId,
                    labOwnerId,
                    sellerId))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  @DisplayName("TC-DB-02 condition_reports and checks become immutable once item is LISTED")
  void tcDb02_conditionReportsAndChecks_lockedAfterPublish() {
    Long itemId = insertItem("AWAITING_INSPECTION", "ACCESSORY");
    Long reportId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO condition_reports
              (consignment_item_id, overall_grade, conclusion, inspector_account_id, inspected_at)
            VALUES (?, 'A', 'ACCEPTED', ?, now())
            RETURNING id
            """,
            Long.class,
            itemId,
            labOwnerId);

    jdbcTemplate.update(
        """
        INSERT INTO condition_report_checks (condition_report_id, check_code, result, note)
        VALUES (?, 'COSMETIC_CONDITION', 'PASS', 'Dep nhu moi')
        """,
        reportId);

    // Before publish, update succeeds
    int updatedBefore =
        jdbcTemplate.update(
            "UPDATE condition_reports SET discrepancy_note = 'Updated pre-publish' WHERE id = ?",
            reportId);
    assertThat(updatedBefore).isEqualTo(1);

    // Transition item to LISTED
    jdbcTemplate.update(
        "UPDATE consignment_items SET status = 'LISTED', agreed_price_vnd = 2000000,"
            + " price_agreed_at = now() WHERE id = ?",
        itemId);

    // UPDATE & DELETE on condition_reports now blocked by trigger
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE condition_reports SET overall_grade = 'D' WHERE id = ?", reportId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () -> jdbcTemplate.update("DELETE FROM condition_reports WHERE id = ?", reportId))
        .isInstanceOf(DataAccessException.class);

    // UPDATE & DELETE on condition_report_checks now blocked by trigger
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE condition_report_checks SET result = 'DEFECTIVE'"
                        + " WHERE condition_report_id = ?",
                    reportId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "DELETE FROM condition_report_checks WHERE condition_report_id = ?", reportId))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  @DisplayName("TC-DB-03 DB constraints reject lab fee > 50% and sale rate sum >= 100%")
  void tcDb03_rateConstraints_rejectInvalidRates() {
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO consignment_lab_settings
                      (film_lab_id, is_accepting_consignments, consignment_fee_rate,
                       slot_minutes, appointments_per_slot)
                    VALUES (?, true, 50.01, 30, 2)
                    """,
                    labId))
        .isInstanceOf(DataAccessException.class);

    Long itemId = insertItem("LISTED", "CAMERA_BODY");
    Long listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings
              (consignment_item_id, film_lab_id, title, description, price_vnd,
               is_pickup_at_lab, is_delivery_available, status,
               consignment_started_at, published_at, expires_at)
            VALUES (?, ?, 'Nikon FM2n Silver Body',
                    'Mo ta chi tiet thiet bi may anh phim ky gui tai Lab day du hon nam muoi ky tu.',
                    2000000, true, false, 'LOCKED', now(), now(), now() + interval '60 days')
            RETURNING id
            """,
            Long.class,
            itemId,
            labId);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO consignment_sales
                      (sale_code, idempotency_key, consignment_listing_id, film_lab_id,
                       buyer_account_id, payment_method, handover_method, status,
                       item_price_vnd, shipping_fee_vnd, total_vnd,
                       consignment_fee_rate, consignment_fee_vnd,
                       commission_rate, commission_vnd, seller_payout_vnd)
                    VALUES (?, ?, ?, ?, ?, 'ONLINE', 'PICKUP_AT_LAB', 'AWAITING_PAYMENT',
                            2000000, 0, 2000000, 60.00, 1200000, 40.00, 800000, 0)
                    """,
                    "CSL-W1-" + suffix,
                    UUID.randomUUID(),
                    listingId,
                    labId,
                    buyerId))
        .isInstanceOf(DataAccessException.class);
  }

  private Long insertItem(String status, String itemType) {
    Long bookingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_bookings
              (booking_code, seller_account_id, film_lab_id, slot_start_at, slot_end_at,
               status, checked_in_at)
            VALUES (?, ?, ?, now() + interval '1 day', now() + interval '1 day 30 minutes',
                    'CHECKED_IN', now())
            RETURNING id
            """,
            Long.class,
            "CBK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
            sellerId,
            labId);

    boolean requiresAgreedPrice =
        "READY_TO_LIST".equals(status) || "LISTED".equals(status) || "SOLD".equals(status);
    if (requiresAgreedPrice) {
      return jdbcTemplate.queryForObject(
          """
          INSERT INTO consignment_items
            (consignment_booking_id, item_type, item_name, seller_description, status,
             agreed_price_vnd, price_agreed_at)
          VALUES (?, ?, 'Test Gear', 'Mo ta thiet bi day du hon hai muoi ky tu', ?, 2500000, now())
          RETURNING id
          """,
          Long.class,
          bookingId,
          itemType,
          status);
    }

    return jdbcTemplate.queryForObject(
        """
        INSERT INTO consignment_items
          (consignment_booking_id, item_type, item_name, seller_description, status)
        VALUES (?, ?, 'Test Gear', 'Mo ta thiet bi day du hon hai muoi ky tu', ?)
        RETURNING id
        """,
        Long.class,
        bookingId,
        itemType,
        status);
  }

  private Long saveAccount(String email, UserAccountRole role) {
    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash(passwordEncoder.encode("Secret@123"));
    account.setRole(role);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setFullName("Wave1 Test " + role.name());
    account.setPhoneNumber("090" + String.format("%07d", Math.abs(email.hashCode()) % 10_000_000));
    account.setTermsAcceptedAt(Instant.now());
    return userAccountRepository.saveAndFlush(account).getId();
  }
}
