package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** P02 · UC11 + BR-36 integration tests on PostgreSQL test schema. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAccountManagementIntegrationTest {

  private static final String BASE = "/api/v1/admin/accounts";
  private static final Pattern TEMP_PASSWORD_PATTERN =
      Pattern.compile("Mật khẩu tạm thời(?: mới)?: (\\S+)");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private PasswordEncoder passwordEncoder;

  @MockitoSpyBean private EmailClient emailClient;

  private FilmLabFixture fixture;
  private UserAccount admin;
  private final List<Long> labIds = new ArrayList<>();
  private final List<Long> accountIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    admin = createAccount(UserAccountRole.ADMIN, "Admin P02");
  }

  @AfterEach
  void cleanUp() {
    for (Long labId : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM commissions WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM commission_debts WHERE film_lab_id = ?", labId);
      jdbcTemplate.update(
          "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
      jdbcTemplate.update(
          "DELETE FROM service_package_scan_options WHERE service_package_id IN"
              + " (SELECT id FROM service_packages WHERE film_lab_id = ?)",
          labId);
      jdbcTemplate.update("DELETE FROM service_packages WHERE film_lab_id = ?", labId);
      jdbcTemplate.update("DELETE FROM film_labs WHERE id = ?", labId);
    }
    if (!accountIds.isEmpty()) {
      for (Long id : accountIds) {
        jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_account_id = ?", id);
        jdbcTemplate.update(
            "DELETE FROM notification_deliveries WHERE notification_id IN"
                + " (SELECT id FROM notifications WHERE user_account_id = ?)",
            id);
        jdbcTemplate.update("DELETE FROM notifications WHERE user_account_id = ?", id);
      }
      for (Long id : accountIds) {
        jdbcTemplate.update(
            "UPDATE user_accounts SET locked_by_account_id = NULL WHERE locked_by_account_id = ?",
            id);
      }
      for (Long id : accountIds) {
        jdbcTemplate.update(
            "DELETE FROM user_accounts WHERE id = ? AND NOT EXISTS"
                + " (SELECT 1 FROM audit_logs WHERE actor_account_id = ?)",
            id,
            id);
      }
    }
    labIds.clear();
    accountIds.clear();
  }

  @Test
  @DisplayName("P02-IT-01 GET /admin/accounts lọc theo role, status, q (kể cả tên lab) và q 1 ký tự trả 400")
  void listAccounts_filtersAndValidation() throws Exception {
    UserAccount owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Chủ Lab Sài Gòn");
    String uniqueLab = "LabP02_" + UUID.randomUUID().toString().substring(0, 8);
    long labId = fixture.createLab(owner, uniqueLab);
    labIds.add(labId);

    mockMvc
        .perform(
            get(BASE)
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .param("q", uniqueLab)
                .param("role", "FILM_LAB_OWNER")
                .param("status", "ACTIVE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(owner.getId()))
        .andExpect(jsonPath("$.content[0].labName").value(uniqueLab));

    mockMvc
        .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, bearer(admin)).param("q", "x"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  @Test
  @DisplayName("P02-IT-02 GET /admin/accounts/{id} trả đúng lab, openOrderCount và công nợ hoa hồng")
  void getAccountDetail_returnsLabOpenOrdersAndDebt() throws Exception {
    UserAccount owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Owner Detail");
    UserAccount photographer = createAccount(UserAccountRole.PHOTOGRAPHER, "Photo Detail");
    long labId = fixture.createLab(owner, "Lab Detail P02");
    labIds.add(labId);
    insertServiceOrder(photographer.getId(), labId, "IN_PROCESSING");
    jdbcTemplate.update(
        """
        INSERT INTO commission_debts
            (film_lab_id, billing_period, due_date, total_amount_vnd, paid_amount_vnd, status)
        VALUES (?, DATE '2026-11-01', DATE '2026-12-10', 250000, 50000, 'PARTIALLY_PAID')
        """,
        labId);

    mockMvc
        .perform(get(BASE + "/" + owner.getId()).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(owner.getId()))
        .andExpect(jsonPath("$.lab.id").value(labId))
        .andExpect(jsonPath("$.openOrderCount").value(1))
        .andExpect(jsonPath("$.outstandingCommissionDebtVnd").value(200000));
  }

  @Test
  @DisplayName("P02-IT-03 Khoá chủ lab có đơn mở cần confirmOpenOrders, xác nhận thì SUSPENDED và mở khoá khôi phục")
  void lockAndUnlockLabOwner_suspendsAndResumesOrdersAndRevokesSessions() throws Exception {
    UserAccount owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Owner Lock");
    UserAccount photographer = createAccount(UserAccountRole.PHOTOGRAPHER, "Photo Lock");
    long labId = fixture.createLab(owner, "Lab Lock P02");
    labIds.add(labId);
    long orderId = insertServiceOrder(photographer.getId(), labId, "IN_PROCESSING");

    // Đăng nhập để lấy access token & refresh token thật
    String loginBody =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email": "%s", "password": "Password123!"}
                        """
                            .formatted(owner.getEmail())))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String accessToken = JsonPath.read(loginBody, "$.accessToken");
    String refreshToken = JsonPath.read(loginBody, "$.refreshToken");

    // Tự khoá -> 409
    mockMvc
        .perform(
            post(BASE + "/" + admin.getId() + "/lock")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason": "Lý do tự khoá không hợp lệ", "confirmOpenOrders": true}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_SELF_LOCK_NOT_ALLOWED"));

    // Chưa confirm -> 409 kèm openOrderCount
    mockMvc
        .perform(
            post(BASE + "/" + owner.getId() + "/lock")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason": "Tạm khoá để xác minh khiếu nại", "confirmOpenOrders": false}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCK_CONFIRMATION_REQUIRED"))
        .andExpect(jsonPath("$.openOrderCount").value(1));

    // Xác nhận khoá -> 200, đơn chuyển SUSPENDED
    mockMvc
        .perform(
            post(BASE + "/" + owner.getId() + "/lock")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason": "Tạm khoá để xác minh khiếu nại", "confirmOpenOrders": true}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("LOCKED"));

    String statusAfterLock =
        jdbcTemplate.queryForObject(
            "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
    assertThat(statusAfterLock).isEqualTo("SUSPENDED");

    // JWT hiện tại lập tức bị 401 và refresh token bị thu hồi
    mockMvc
        .perform(
            get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
        .andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"refreshToken": "%s"}
                    """.formatted(refreshToken)))
        .andExpect(status().isUnauthorized());

    // Mở khoá -> đơn quay về IN_PROCESSING
    mockMvc
        .perform(
            post(BASE + "/" + owner.getId() + "/unlock")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    String statusAfterUnlock =
        jdbcTemplate.queryForObject(
            "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
    assertThat(statusAfterUnlock).isEqualTo("IN_PROCESSING");
  }

  @Test
  @DisplayName("P02-IT-04 Tạo Moderator + đăng nhập mật khẩu tạm + thu hồi quyền + non-Moderator 422 + non-Admin 403")
  void moderatorLifecycleAndResendCredentials() throws Exception {
    String modEmail = "mod-p02-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";

    String createdJson =
        mockMvc
            .perform(
                post(BASE + "/moderators")
                    .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email": "%s", "fullName": "Kiểm Duyệt Viên P02"}
                        """
                            .formatted(modEmail)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role").value("MODERATOR"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long modId = ((Number) JsonPath.read(createdJson, "$.id")).longValue();
    accountIds.add(modId);

    ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
    verify(emailClient, atLeastOnce()).send(eq(modEmail), anyString(), bodyCaptor.capture());
    String tempPassword = extractTempPassword(bodyCaptor.getValue());

    // Moderator đăng nhập được bằng mật khẩu tạm
    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email": "%s", "password": "%s"}
                    """
                        .formatted(modEmail, tempPassword)))
        .andExpect(status().isOk());

    // Thu hồi quyền Moderator -> 204, status = INACTIVE & deleted_at != NULL
    mockMvc
        .perform(
            delete(BASE + "/" + modId + "/moderator")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isNoContent());

    UserAccount revoked = userAccountRepository.findById(modId).orElseThrow();
    assertThat(revoked.getStatus()).isEqualTo(UserAccountStatus.INACTIVE);
    assertThat(revoked.getDeletedAt()).isNotNull();

    // Thu hồi tài khoản không phải Moderator -> 422
    UserAccount photographer = createAccount(UserAccountRole.PHOTOGRAPHER, "Not Mod");
    mockMvc
        .perform(
            delete(BASE + "/" + photographer.getId() + "/moderator")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_ROLE_CHANGE_NOT_ALLOWED"));

    // Non-Admin -> 403
    mockMvc
        .perform(get(BASE).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isForbidden());

    // Resend credentials cho FILM_LAB_OWNER -> 204 & mật khẩu mới hoạt động
    UserAccount owner = createAccount(UserAccountRole.FILM_LAB_OWNER, "Owner Resend");
    mockMvc
        .perform(
            post(BASE + "/" + owner.getId() + "/resend-credentials")
                .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isNoContent());

    ArgumentCaptor<String> ownerBodyCaptor = ArgumentCaptor.forClass(String.class);
    verify(emailClient, atLeastOnce())
        .send(eq(owner.getEmail()), anyString(), ownerBodyCaptor.capture());
    String newOwnerPassword = extractTempPassword(ownerBodyCaptor.getValue());

    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email": "%s", "password": "%s"}
                    """
                        .formatted(owner.getEmail(), newOwnerPassword)))
        .andExpect(status().isOk());
  }

  private UserAccount createAccount(UserAccountRole role, String fullName) {
    UserAccount account = new UserAccount();
    account.setEmail("p02-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
    account.setPasswordHash(passwordEncoder.encode("Password123!"));
    account.setFullName(fullName);
    account.setRole(role);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(Instant.now());
    account.setTermsAcceptedAt(Instant.now());
    UserAccount saved = userAccountRepository.saveAndFlush(account);
    accountIds.add(saved.getId());
    return saved;
  }

  private long insertServiceOrder(Long photographerId, Long labId, String status) {
    String code = "ORD-P02-" + UUID.randomUUID().toString().substring(0, 8);
    Long id =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders (
                order_code, idempotency_key, photographer_account_id, film_lab_id,
                payment_method, film_handover_method, service_tier, status,
                estimated_total_vnd, expected_return_at
            ) VALUES (?, ?, ?, ?, 'ONLINE', 'SELF_DROP_OFF', 'STANDARD', ?, 120000, now() + interval '5 days')
            RETURNING id
            """,
            Long.class,
            code,
            UUID.randomUUID(),
            photographerId,
            labId,
            status);
    return id != null ? id : 0L;
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  private static String extractTempPassword(String emailBody) {
    Matcher matcher = TEMP_PASSWORD_PATTERN.matcher(emailBody);
    assertThat(matcher.find()).as("Temp password must be present in email body").isTrue();
    return matcher.group(1);
  }
}
