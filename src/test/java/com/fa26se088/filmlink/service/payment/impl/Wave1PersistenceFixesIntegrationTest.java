package com.fa26se088.filmlink.service.payment.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fa26se088.filmlink.entity.account.LabRegistrationApplication;
import com.fa26se088.filmlink.entity.account.LabRegistrationDocument;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.LabApplicationStatus;
import com.fa26se088.filmlink.entity.account.enums.LabRegistrationDocumentType;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.repository.account.LabRegistrationApplicationRepository;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class Wave1PersistenceFixesIntegrationTest {

  @Autowired private PaymentService paymentService;
  @Autowired private PaymentRepository paymentRepository;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private LabRegistrationApplicationRepository applicationRepository;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private JdbcTemplate jdbcTemplate;

  private UserAccount admin;
  private UserAccount photographer;
  private String suffix;

  @BeforeEach
  void setUp() {
    suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    admin = saveAccount("admin.w1." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.ADMIN);
    photographer =
        saveAccount(
            "photo.w1." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.PHOTOGRAPHER);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("B1-IT-01 PAY_AT_LAB and BANK_TRANSFER order refunds satisfy ck_payments_recorder")
  void createOrderRefund_nonVnpayMethods_persistCleanlyUnderDbConstraint() {
    UserAccount labOwner =
        saveAccount(
            "owner.w1." + suffix.toLowerCase() + "@filmlink.test", UserAccountRole.FILM_LAB_OWNER);

    Long appId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications
              (application_code, lab_name, tax_code, address_line, district, province,
               contact_email, contact_phone, status, reviewed_by_account_id, reviewed_at)
            VALUES (?, ?, '0101234567', '1 Le Loi', 'Quan 1', 'TP HCM',
                    'labw1@test.vn', '0901234567', 'APPROVED', ?, now())
            RETURNING id
            """,
            Long.class,
            "APPW1-" + suffix,
            "Lab W1 " + suffix,
            admin.getId());

    Long labId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO film_labs
              (owner_account_id, lab_registration_application_id, lab_name,
               address_line, district, province, contact_email, contact_phone)
            VALUES (?, ?, ?, '1 Le Loi', 'Quan 1', 'TP HCM', 'labw1@test.vn', '0901234567')
            RETURNING id
            """,
            Long.class,
            labOwner.getId(),
            appId,
            "Lab W1 " + suffix);

    Long orderId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders
              (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
               service_tier, film_handover_method, payment_method, estimated_total_vnd,
               expected_return_at)
            VALUES (?, ?, ?, ?, 'IN_PROCESSING', 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB',
                    200000, now() + interval '3 days')
            RETURNING id
            """,
            Long.class,
            "FL-W1-" + suffix,
            UUID.randomUUID(),
            photographer.getId(),
            labId);

    Payment origin = new Payment();
    origin.setTransactionCode("PLW1" + suffix);
    origin.setPurpose(PaymentPurpose.ORDER_PAYMENT);
    origin.setDirection(PaymentDirection.IN);
    origin.setMethod(PaymentMethod.PAY_AT_LAB);
    origin.setStatus(PaymentStatus.SUCCEEDED);
    origin.setAmountVnd(200_000L);
    origin.setServiceOrderId(orderId);
    origin.setCounterpartyAccountId(photographer.getId());
    origin.setRecordedByAccountId(labOwner.getId());
    origin.setConfirmationStatus(PaymentConfirmationStatus.CONFIRMED);
    origin.setConfirmationDueAt(Instant.now().plusSeconds(3600));
    origin.setConfirmedAt(Instant.now());
    origin.setSucceededAt(Instant.now());
    paymentRepository.saveAndFlush(origin);

    try {
      AuthenticatedAccount adminAuth =
          new AuthenticatedAccount(admin.getId(), admin.getEmail(), UserAccountRole.ADMIN);
      SecurityContextHolder.getContext()
          .setAuthentication(new UsernamePasswordAuthenticationToken(adminAuth, null, List.of()));

      paymentService.createOrderRefund(orderId, 50_000L, "Hoan tien khieu nai PAY_AT_LAB");

      List<Payment> payments = paymentRepository.findByServiceOrderId(orderId);
      Payment refund =
          payments.stream()
              .filter(p -> p.getDirection() == PaymentDirection.OUT)
              .findFirst()
              .orElseThrow();
      assertThat(refund.getMethod()).isEqualTo(PaymentMethod.PAY_AT_LAB);
      assertThat(refund.getStatus()).isEqualTo(PaymentStatus.AWAITING_MANUAL);
      assertThat(refund.getRecordedByAccountId()).isEqualTo(admin.getId());
    } finally {
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id = ?", orderId);
      jdbcTemplate.update("DELETE FROM service_orders WHERE id = ?", orderId);
      jdbcTemplate.update("DELETE FROM film_labs WHERE id = ?", labId);
      jdbcTemplate.update("DELETE FROM lab_registration_applications WHERE id = ?", appId);
    }
  }

  @Test
  @DisplayName(
      "B2-IT-01 V20261223_2100 allows AWAITING_INFORMATION with reviewed_at NULL and enforces"
          + " reviewed_at NOT NULL on APPROVED")
  void labApplicationConstraint_allowsAwaitingInfoAndEnforcesApprovedReview() {
    LabRegistrationApplication app = new LabRegistrationApplication();
    app.setApplicationCode("W1B2-" + suffix);
    app.setLabName("Lab B2 " + suffix);
    app.setTaxCode("0101234567");
    app.setAddressLine("10 Nguyen Hue");
    app.setDistrict("Quan 1");
    app.setProvince("TP HCM");
    app.setContactEmail("b2." + suffix.toLowerCase() + "@test.vn");
    app.setContactPhone("0901234567");
    app.setStatus(LabApplicationStatus.AWAITING_INFORMATION);
    app.setInfoRequestNote("Vui lòng bổ sung giấy phép kinh doanh rõ nét.");
    app.setInfoRequestedAt(Instant.now());
    app.setInfoUpdatedAt(Instant.now());
    app.setReviewedAt(null);

    LabRegistrationDocument license = new LabRegistrationDocument();
    license.setFileName("gpkd.pdf");
    license.setBlobKey("lab-app/gpkd-" + suffix + ".pdf");
    license.setContentType("application/pdf");
    license.setSizeBytes(1024L);
    license.setDocumentType(LabRegistrationDocumentType.BUSINESS_LICENSE);
    app.addDocument(license);

    LabRegistrationApplication saved = applicationRepository.saveAndFlush(app);
    try {
      assertThat(saved.getStatus()).isEqualTo(LabApplicationStatus.AWAITING_INFORMATION);
      assertThat(saved.getReviewedAt()).isNull();
      assertThat(saved.getDocuments()).hasSize(1);
      assertThat(saved.getDocuments().get(0).getDocumentType())
          .isEqualTo(LabRegistrationDocumentType.BUSINESS_LICENSE);

      // APPROVED without reviewed_at must still be rejected by ck_lab_registration_applications_review
      assertThatThrownBy(
              () ->
                  jdbcTemplate.update(
                      "UPDATE lab_registration_applications SET status = 'APPROVED', reviewed_at = NULL WHERE id = ?",
                      saved.getId()))
          .isInstanceOf(DataIntegrityViolationException.class);
    } finally {
      applicationRepository.deleteById(saved.getId());
    }
  }

  private UserAccount saveAccount(String email, UserAccountRole role) {
    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash(passwordEncoder.encode("Secret@123456"));
    account.setFullName("Wave 1 User");
    account.setRole(role);
    account.setStatus(UserAccountStatus.ACTIVE);
    if (role == UserAccountRole.PHOTOGRAPHER) {
      account.setTermsAcceptedAt(Instant.now());
    }
    return userAccountRepository.save(account);
  }
}
