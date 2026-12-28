package com.fa26se088.filmlink.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P12 · Non-Screen #28 Nhắc người mua nhận thiết bị ký gửi (ngày 7/12/14). */
@SpringBootTest
@ActiveProfiles("test")
class ConsignmentCollectionReminderJobIntegrationTest {

  @Autowired private ConsignmentCollectionReminderJob job;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long labOwnerId;
  private Long sellerId;
  private Long buyerId;
  private Long adminId;
  private Long appId;
  private Long labId;
  private Long bookingId;
  private Long itemId;
  private Long listingId;
  private Long saleId;
  private Long paymentId;

  @BeforeEach
  void setUp() {
    String tag = UUID.randomUUID().toString().substring(0, 8);
    labOwnerId = createUser("p12-lab-" + tag + "@test.com", "Lab P12", UserAccountRole.FILM_LAB_OWNER);
    sellerId = createUser("p12-seller-" + tag + "@test.com", "Seller P12", UserAccountRole.PHOTOGRAPHER);
    buyerId = createUser("p12-buyer-" + tag + "@test.com", "Buyer P12", UserAccountRole.PHOTOGRAPHER);
    adminId = createUser("p12-admin-" + tag + "@test.com", "Admin P12", UserAccountRole.ADMIN);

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
            "AP12-" + tag,
            "Lab P12 " + tag,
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
            "Lab P12 " + tag);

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
            "CBK-P12-" + tag,
            sellerId,
            labId,
            Timestamp.from(now.minus(20, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(20, ChronoUnit.DAYS).plus(1, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(20, ChronoUnit.DAYS)));

    itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items (
              consignment_booking_id, item_type, item_name, seller_description,
              desired_price_vnd, status, agreed_price_vnd, price_agreed_at
            ) VALUES (?, 'CAMERA_BODY', 'Pentax K1000',
              'Máy ảnh film cơ hoàn toàn Pentax K1000 đã được kiểm định kỹ tại phòng lab.',
              2600000, 'LISTED', 2500000, ?)
            RETURNING id
            """,
            Long.class,
            bookingId,
            Timestamp.from(now.minus(20, ChronoUnit.DAYS)));

    listingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_listings (
              consignment_item_id, film_lab_id, title, description, price_vnd,
              is_pickup_at_lab, is_delivery_available, status,
              consignment_started_at, expires_at, extension_count, published_at, version
            ) VALUES (?, ?, 'Pentax K1000 Classic',
              'Máy ảnh film cơ hoàn toàn Pentax K1000 đã được kiểm định kỹ tại phòng lab.',
              2500000, true, false, 'LOCKED', ?, ?, 0, ?, 0)
            RETURNING id
            """,
            Long.class,
            itemId,
            labId,
            Timestamp.from(now.minus(20, ChronoUnit.DAYS)),
            Timestamp.from(now.plus(40, ChronoUnit.DAYS)),
            Timestamp.from(now.minus(20, ChronoUnit.DAYS)));

    saleId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_sales (
              sale_code, idempotency_key, consignment_listing_id, film_lab_id, buyer_account_id,
              payment_method, handover_method, status,
              item_price_vnd, shipping_fee_vnd, total_vnd, payment_due_at,
              collection_reminder_count,
              consignment_fee_rate, consignment_fee_vnd, commission_rate, commission_vnd, seller_payout_vnd, version
            ) VALUES (?, ?, ?, ?, ?, 'ONLINE', 'PICKUP_AT_LAB', 'AWAITING_HANDOVER',
              2500000, 0, 2500000, ?, 0, 10.00, 250000, 5.00, 125000, 2125000, 0)
            RETURNING id
            """,
            Long.class,
            "CS-P12-" + tag,
            UUID.randomUUID(),
            listingId,
            labId,
            buyerId,
            Timestamp.from(now.minus(15, ChronoUnit.DAYS)));

    paymentId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO payments (
              transaction_code, consignment_sale_id, counterparty_account_id,
              purpose, direction, method, amount_vnd, status,
              payment_url_expires_at, succeeded_at
            ) VALUES (?, ?, ?, 'SALE_PAYMENT', 'IN', 'VNPAY', 2500000, 'SUCCEEDED', ?, ?)
            RETURNING id
            """,
            Long.class,
            "PAY-P12-" + tag,
            saleId,
            buyerId,
            Timestamp.from(now.minus(15, ChronoUnit.DAYS).plus(15, ChronoUnit.MINUTES)),
            Timestamp.from(now.minus(7, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS)));
  }

  @AfterEach
  void tearDown() {
    transactionTemplate.executeWithoutResult(
        status -> {
          jdbcTemplate.update(
              "UPDATE consignment_sales SET status = 'CANCELLED', cancelled_at = now(), cancellation_reason = 'ADMIN_DECISION' WHERE id = ? AND status = 'AWAITING_HANDOVER'",
              saleId);
        });
  }

  @Test
  @DisplayName("P12-01 Day 7 -> 1, Day 12 -> 2, Day 14 -> Admin alert once (count stays 2) & idempotent")
  void day7Day12Day14TransitionsAndDedup() {
    Instant now = Instant.now();

    // Day 7 -> count 0 -> 1
    job.run();
    assertThat(reminderCount()).isEqualTo(1);
    assertThat(buyerNotifCount()).isEqualTo(1);

    // Re-run on Day 7 -> no spam
    job.run();
    assertThat(reminderCount()).isEqualTo(1);
    assertThat(buyerNotifCount()).isEqualTo(1);

    // Move payment succeeded_at to Day 12 -> count 1 -> 2
    jdbcTemplate.update(
        "UPDATE payments SET succeeded_at = ? WHERE id = ?",
        Timestamp.from(now.minus(12, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS)),
        paymentId);
    job.run();
    assertThat(reminderCount()).isEqualTo(2);
    assertThat(buyerNotifCount()).isEqualTo(2);

    // Move payment succeeded_at to Day 14 -> Admin alert ONCE, count stays 2
    jdbcTemplate.update(
        "UPDATE payments SET succeeded_at = ? WHERE id = ?",
        Timestamp.from(now.minus(14, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS)),
        paymentId);
    job.run();
    assertThat(reminderCount()).isEqualTo(2);
    assertThat(adminAlertAuditCount()).isEqualTo(1);

    // Re-run on Day 15 -> deduped via audit_logs, still 1 audit row
    job.run();
    assertThat(reminderCount()).isEqualTo(2);
    assertThat(adminAlertAuditCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("P12-02 Handed-over COMPLETED sale is skipped")
  void completedSaleSkipped() {
    Instant now = Instant.now();
    jdbcTemplate.update(
        "UPDATE consignment_sales SET status = 'COMPLETED', handed_over_at = ?, return_window_ends_at = ? WHERE id = ?",
        Timestamp.from(now.minus(1, ChronoUnit.DAYS)),
        Timestamp.from(now.plus(6, ChronoUnit.DAYS)),
        saleId);

    job.run();
    assertThat(reminderCount()).isEqualTo(0);
    assertThat(buyerNotifCount()).isEqualTo(0);
  }

  private Integer reminderCount() {
    return jdbcTemplate.queryForObject(
        "SELECT collection_reminder_count FROM consignment_sales WHERE id = ?",
        Integer.class,
        saleId);
  }

  private Integer buyerNotifCount() {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM notifications WHERE user_account_id = ?",
        Integer.class,
        buyerId);
  }

  private Integer adminAlertAuditCount() {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM audit_logs WHERE target_type = 'CONSIGNMENT_SALE' AND target_id = ? AND action = 'CONSIGNMENT_UNCOLLECTED_ADMIN_ALERTED'",
        Integer.class,
        saleId);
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
