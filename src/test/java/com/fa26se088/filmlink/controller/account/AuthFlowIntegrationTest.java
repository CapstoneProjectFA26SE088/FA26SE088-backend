package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.entity.account.OtpCode;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.repository.account.OtpCodeRepository;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Luồng UC06 → UC01 chạy trên DB thật (schema test): đăng ký → OTP → xác thực email → /me →
 * refresh → đăng xuất. {@link EmailClient} được thay bằng mock để đọc mã OTP.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowIntegrationTest {

  private static final String PASSWORD = "secret123";

  @Autowired private MockMvc mockMvc;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private OtpCodeRepository otpCodeRepository;
  @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

  @MockitoBean private EmailClient emailClient;

  private final String email = "it-" + UUID.randomUUID() + "@example.com";

  /** Xoá tài khoản thử nếu chưa bị tham chiếu bởi bảng append-only {@code audit_logs}. */
  @AfterEach
  void cleanUp() {
    userAccountRepository
        .findByEmail(email)
        .ifPresent(
            acc -> {
              Integer refs =
                  jdbcTemplate.queryForObject(
                      "SELECT count(*) FROM audit_logs WHERE actor_account_id = ?",
                      Integer.class,
                      acc.getId());
              if (refs == null || refs == 0) {
                userAccountRepository.delete(acc);
              }
            });
  }

  @Test
  @DisplayName("TC-F01-01 register -> OTP -> verify-email: ACTIVE, 200 access + refresh token"
      + " (kèm refresh xoay vòng, logout)")
  void registerVerifyRefreshLogoutFlow() throws Exception {
    // UC06 bước 1–2: đăng ký, tài khoản chưa xác thực, không có mật khẩu trong response.
    postJson("/api/v1/auth/register", registerBody(email.toUpperCase(Locale.ROOT)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value(email))
        .andExpect(jsonPath("$.role").value("PHOTOGRAPHER"))
        .andExpect(jsonPath("$.status").value("PENDING_VERIFICATION"))
        .andExpect(jsonPath("$.password").doesNotExist())
        .andExpect(jsonPath("$.passwordHash").doesNotExist());
    String otp = capturedOtp();

    // UC01: chưa xác thực email thì không đăng nhập được.
    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_NOT_VERIFIED"));

    // OTP sai: 422 MSG11, số lần sai được lưu dù request lỗi.
    postJson("/api/v1/auth/verify-email", verifyBody(otp.equals("000000") ? "111111" : "000000"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_INVALID"))
        .andExpect(jsonPath("$.messageCode").value("MSG11"));
    assertThat(otpCodeRepository.findAll())
        .filteredOn(code -> code.getUserAccount().getId().equals(accountId()))
        .extracting(OtpCode::getFailedAttempts)
        .containsExactly((short) 1);

    // UC06 bước 3: OTP đúng → kích hoạt và tự đăng nhập.
    String tokens =
        postJson("/api/v1/auth/verify-email", verifyBody(otp))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.refreshToken").isNotEmpty())
            .andExpect(jsonPath("$.expiresIn").value(900))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String accessToken = JsonPath.read(tokens, "$.accessToken");
    String firstRefreshToken = JsonPath.read(tokens, "$.refreshToken");

    mockMvc
        .perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value(email))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.emailVerifiedAt").isNotEmpty());

    // NFR-SEC-01: refresh xoay vòng, token cũ không dùng lại được.
    String rotated =
        postJson("/api/v1/auth/refresh", refreshBody(firstRefreshToken))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String secondRefreshToken = JsonPath.read(rotated, "$.refreshToken");
    String secondAccessToken = JsonPath.read(rotated, "$.accessToken");
    assertThat(secondRefreshToken).isNotEqualTo(firstRefreshToken);

    postJson("/api/v1/auth/refresh", refreshBody(firstRefreshToken))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_TOKEN"));

    // UC01 bước 3: đăng xuất thu hồi refresh token.
    mockMvc
        .perform(
            post("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, bearer(secondAccessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content(refreshBody(secondRefreshToken)))
        .andExpect(status().isNoContent());

    postJson("/api/v1/auth/refresh", refreshBody(secondRefreshToken))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_TOKEN"));
  }

  /**
   * TC-F01-02 (AUD-11): OTP tạo 6 phút trước (hết hạn sau 5 phút) → 422 ACCOUNT_OTP_INVALID
   * (MSG11), failed_attempts không đổi (vẫn 0), tài khoản vẫn PENDING_VERIFICATION.
   */
  @Test
  @DisplayName("TC-F01-02 verify-email với OTP tạo 6 phút trước -> 422 MSG11, failed_attempts giữ"
      + " nguyên 0, vẫn PENDING")
  void tcF0102_expiredOtp_returns422WithoutMutatingFailedAttempts() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    String otp = capturedOtp();
    Long accountId = accountId();
    jdbcTemplate.update(
        "UPDATE otp_codes SET created_at = now() - interval '6 minutes',"
            + " expires_at = now() - interval '1 minute' WHERE user_account_id = ?",
        accountId);

    postJson("/api/v1/auth/verify-email", verifyBody(otp))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_INVALID"))
        .andExpect(jsonPath("$.messageCode").value("MSG11"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT failed_attempts FROM otp_codes WHERE user_account_id = ?",
                Integer.class,
                accountId))
        .isZero();
    assertThat(userAccountRepository.findByEmail(email).orElseThrow().getStatus())
        .isEqualTo(com.fa26se088.filmlink.entity.account.enums.UserAccountStatus.PENDING_VERIFICATION);
  }

  @Test
  @DisplayName("Wave OTP-1: PENDING_VERIFICATION hết hạn OTP -> login 403 -> resendOtp -> verify ACTIVE")
  void pendingAccount_expiredOtp_loginBlocked_resendAndVerifySucceeds() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    String oldOtp = capturedOtp();
    Long accountId = accountId();
    jdbcTemplate.update(
        "UPDATE otp_codes SET created_at = now() - interval '6 minutes',"
            + " expires_at = now() - interval '1 minute' WHERE user_account_id = ?",
        accountId);

    // Login trả 403 ACCOUNT_NOT_VERIFIED
    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_NOT_VERIFIED"));

    // Resend OTP và xác thực mã mới thành công; mã cũ vẫn bị từ chối
    postJson("/api/v1/auth/resend-otp", "{\"email\":\"" + email + "\"}")
        .andExpect(status().isNoContent());
    String newOtp = capturedOtp();
    if (!newOtp.equals(oldOtp)) {
      postJson("/api/v1/auth/verify-email", verifyBody(oldOtp))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_INVALID"));
    }

    // Gọi resend ngay lập tức -> 429 kèm Retry-After và retryAfterSeconds
    postJson("/api/v1/auth/resend-otp", "{\"email\":\"" + email + "\"}")
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_RESEND_TOO_FAST"))
        .andExpect(jsonPath("$.retryAfterSeconds").isNumber());

    postJson("/api/v1/auth/verify-email", verifyBody(newOtp))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty());
  }

  @Test
  @DisplayName("Wave OTP-1 (AUD-03, AUD-01): must_change_password chặn API nghiệp vụ, cho phép /me và đổi mật khẩu; đổi mật khẩu vô hiệu hoá access JWT cũ ngay lập tức")
  void mustChangePassword_gateAndTokenVersionRevocation() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    String otp = capturedOtp();
    postJson("/api/v1/auth/verify-email", verifyBody(otp)).andExpect(status().isOk());

    UserAccount acc = userAccountRepository.findByEmail(email).orElseThrow();
    acc.setMustChangePassword(true);
    userAccountRepository.saveAndFlush(acc);

    String loginJson =
        postJson("/api/v1/auth/login", loginBody(PASSWORD))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(true))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String oldAccessToken = JsonPath.read(loginJson, "$.accessToken");

    // Cho phép GET /api/v1/accounts/me
    mockMvc
        .perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, bearer(oldAccessToken)))
        .andExpect(status().isOk());

    // Chặn API nghiệp vụ khác (ví dụ GET /api/v1/notifications) -> 403 ACCOUNT_MUST_CHANGE_PASSWORD
    mockMvc
        .perform(
            get("/api/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, bearer(oldAccessToken)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_MUST_CHANGE_PASSWORD"));

    // Cho phép PUT /api/v1/accounts/me/password
    mockMvc
        .perform(
            put("/api/v1/accounts/me/password")
                .header(HttpHeaders.AUTHORIZATION, bearer(oldAccessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"oldPassword\":\"" + PASSWORD + "\",\"newPassword\":\"NewSecret456\"}"))
        .andExpect(status().isNoContent());

    // Access JWT cũ bị từ chối ngay lập tức do token_version tăng -> 401
    mockMvc
        .perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, bearer(oldAccessToken)))
        .andExpect(status().isUnauthorized());

    // Đăng nhập lại bằng mật khẩu mới -> 200 và gọi API bình thường
    String freshLoginJson =
        postJson("/api/v1/auth/login", loginBody("NewSecret456"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String freshAccessToken = JsonPath.read(freshLoginJson, "$.accessToken");
    mockMvc
        .perform(
            get("/api/v1/notifications")
                .header(HttpHeaders.AUTHORIZATION, bearer(freshAccessToken)))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("Wave OTP-1 (AUD-05): tài khoản INACTIVE đăng nhập bị từ chối 403 ACCOUNT_INACTIVE")
  void inactiveAccount_loginReturns403() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    postJson("/api/v1/auth/verify-email", verifyBody(capturedOtp())).andExpect(status().isOk());

    UserAccount acc = userAccountRepository.findByEmail(email).orElseThrow();
    acc.setStatus(com.fa26se088.filmlink.entity.account.enums.UserAccountStatus.INACTIVE);
    acc.setDeletedAt(Instant.now());
    userAccountRepository.saveAndFlush(acc);

    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INACTIVE"));
  }

  /**
   * TC-F01-03: 1) đăng ký lại email đã dùng → 422 ACCOUNT_REGISTRATION_REJECTED (lỗi chung);
   * 2) refresh bằng token đã xoay vòng → 401 ACCOUNT_INVALID_TOKEN.
   */
  @Test
  @DisplayName("TC-F01-03 email đã dùng -> 422 REGISTRATION_REJECTED; refresh token cũ -> 401"
      + " INVALID_TOKEN")
  void tcF0103_duplicateEmailAndRotatedRefreshToken() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    String tokens =
        postJson("/api/v1/auth/verify-email", verifyBody(capturedOtp()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String oldRefreshToken = JsonPath.read(tokens, "$.refreshToken");

    // 1) Đăng ký lại cùng email: lỗi chung chung, không lộ việc email đã tồn tại.
    postJson("/api/v1/auth/register", registerBody(email))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_REGISTRATION_REJECTED"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_accounts WHERE email = ?", Integer.class, email))
        .isEqualTo(1);

    // 2) Xoay vòng refresh token rồi dùng lại token cũ.
    postJson("/api/v1/auth/refresh", refreshBody(oldRefreshToken)).andExpect(status().isOk());
    postJson("/api/v1/auth/refresh", refreshBody(oldRefreshToken))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_TOKEN"));
  }

  @Test
  void loginAfterVerification() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    postJson("/api/v1/auth/verify-email", verifyBody(capturedOtp())).andExpect(status().isOk());

    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.refreshToken").isNotEmpty());

    // MSG09: một lỗi chung cho sai mật khẩu.
    postJson("/api/v1/auth/login", loginBody("wrong-pass1"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_CREDENTIALS"))
        .andExpect(jsonPath("$.messageCode").value("MSG09"));

    // UC06: email trùng trả lỗi chung chung.
    postJson("/api/v1/auth/register", registerBody(email))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_REGISTRATION_REJECTED"));
  }

  /**
   * NFR-SEC-07 & MSG10: 5 lần sai liên tiếp trong 15 phút → khoá 15 phút.
   * Đăng nhập đúng khi hết thời gian khoá sẽ thành công và reset bộ đếm.
   */
  @Test
  void loginLockoutAfterFiveFailedAttempts() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    postJson("/api/v1/auth/verify-email", verifyBody(capturedOtp())).andExpect(status().isOk());

    // 4 lần đầu nhập sai: 401 MSG09, chưa bị khóa
    for (int i = 1; i <= 4; i++) {
      postJson("/api/v1/auth/login", loginBody("wrong-pass" + i))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_CREDENTIALS"))
          .andExpect(jsonPath("$.messageCode").value("MSG09"));
    }

    UserAccount account = userAccountRepository.findByEmail(email).orElseThrow();
    assertThat(account.getFailedLoginCount()).isEqualTo((short) 4);
    assertThat(account.getLoginLockedUntil()).isNull();

    // Lần thứ 5 sai: trả 401 MSG09 nhưng kích hoạt khóa tạm thời
    postJson("/api/v1/auth/login", loginBody("wrong-pass5"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_INVALID_CREDENTIALS"))
        .andExpect(jsonPath("$.messageCode").value("MSG09"));

    account = userAccountRepository.findByEmail(email).orElseThrow();
    assertThat(account.getFailedLoginCount()).isEqualTo((short) 5);
    assertThat(account.getLoginLockedUntil()).isNotNull();

    // Lần thứ 6 với mật khẩu ĐÚNG: bị từ chối 429 MSG10 vì đang trong 15 phút khóa
    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_TEMPORARILY_LOCKED"))
        .andExpect(jsonPath("$.messageCode").value("MSG10"));

    // Giả lập hết thời gian khóa 15 phút
    account.setLoginLockedUntil(Instant.now().minusSeconds(1));
    userAccountRepository.save(account);

    // Đăng nhập lại với mật khẩu đúng: thành công và reset bộ đếm về 0, khóa về null
    postJson("/api/v1/auth/login", loginBody(PASSWORD))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accessToken").isNotEmpty())
        .andExpect(jsonPath("$.refreshToken").isNotEmpty());

    account = userAccountRepository.findByEmail(email).orElseThrow();
    assertThat(account.getFailedLoginCount()).isEqualTo((short) 0);
    assertThat(account.getLoginLockedUntil()).isNull();
  }

  @Test
  void invalidRegisterBodyReturnsFieldErrors() throws Exception {
    String body =
        """
        {"email":"not-an-email","password":"onlyletters","fullName":"A","termsAccepted":false}
        """;
    postJson("/api/v1/auth/register", body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.errors[?(@.field == 'email')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'password')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'fullName')]").exists())
        .andExpect(jsonPath("$.errors[?(@.field == 'termsAccepted')]").exists());
  }

  @Test
  void resendOtpFlow_enforcesCooldownRateLimitAndInvalidatesOldOtp() throws Exception {
    postJson("/api/v1/auth/register", registerBody(email)).andExpect(status().isCreated());
    String firstOtp = capturedOtp();

    // 1. Gửi lại ngay lập tức (< 60s) → 429 TOO_MANY_REQUESTS (MSG12)
    postJson("/api/v1/auth/resend-otp", resendBody())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_RESEND_TOO_FAST"))
        .andExpect(jsonPath("$.messageCode").value("MSG12"));

    // Giả lập đã qua 65 giây kể từ khi đăng ký
    OtpCode firstCodeEntity = otpCodeRepository.findAll().stream()
        .filter(c -> c.getUserAccount().getId().equals(accountId()))
        .findFirst().orElseThrow();
    jdbcTemplate.update(
        "UPDATE otp_codes SET created_at = ? WHERE id = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(65)),
        firstCodeEntity.getId());

    // 2. Gửi lại sau ≥ 60s (lần 1) → 204 No Content thành công
    postJson("/api/v1/auth/resend-otp", resendBody())
        .andExpect(status().isNoContent());

    String secondOtp = capturedOtp();
    assertThat(secondOtp).isNotEqualTo(firstOtp);

    // 3. Thử dùng mã cũ (firstOtp) để xác thực → 422 ACCOUNT_OTP_INVALID (MSG11) vì đã bị vô hiệu
    postJson("/api/v1/auth/verify-email", verifyBody(firstOtp))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_INVALID"))
        .andExpect(jsonPath("$.messageCode").value("MSG11"));

    // Giả lập qua tiếp 65 giây cho mã thứ 2
    OtpCode secondCodeEntity = otpCodeRepository.findAll().stream()
        .filter(c -> c.getUserAccount().getId().equals(accountId()))
        .filter(c -> !c.getId().equals(firstCodeEntity.getId()))
        .findFirst().orElseThrow();
    jdbcTemplate.update(
        "UPDATE otp_codes SET created_at = ? WHERE id = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(65)),
        secondCodeEntity.getId());

    // 4. Gửi lại sau ≥ 60s (lần 2) → 204 No Content (lúc này tổng cộng 3 mã đã được sinh trong 15 phút)
    postJson("/api/v1/auth/resend-otp", resendBody())
        .andExpect(status().isNoContent());

    String thirdOtp = capturedOtp();
    assertThat(thirdOtp).isNotEqualTo(secondOtp);

    // Giả lập qua tiếp 65 giây cho mã thứ 3 để tránh rule 60 giây
    OtpCode thirdCodeEntity = otpCodeRepository.findAll().stream()
        .filter(c -> c.getUserAccount().getId().equals(accountId()))
        .max(java.util.Comparator.comparing(OtpCode::getId)).orElseThrow();
    jdbcTemplate.update(
        "UPDATE otp_codes SET created_at = ? WHERE id = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(65)),
        thirdCodeEntity.getId());

    // 5. Gửi lại lần tiếp theo trong 15 phút (đã đạt giới hạn 3 mã / 15 phút) → 429 ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED (MSG12)
    postJson("/api/v1/auth/resend-otp", resendBody())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.errorCode").value("ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED"))
        .andExpect(jsonPath("$.messageCode").value("MSG12"));

    // 6. Mã mới nhất (thirdOtp) vẫn xác thực thành công và kích hoạt tài khoản
    postJson("/api/v1/auth/verify-email", verifyBody(thirdOtp))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.accessToken").isNotEmpty());

    UserAccount account = userAccountRepository.findByEmail(email).orElseThrow();
    assertThat(account.getStatus()).isEqualTo(com.fa26se088.filmlink.entity.account.enums.UserAccountStatus.ACTIVE);
  }

  private ResultActions postJson(String path, String body) throws Exception {
    return mockMvc.perform(
        post(path)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String capturedOtp() {
    ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
    verify(emailClient, org.mockito.Mockito.atLeastOnce()).send(eq(email), anyString(), bodyCaptor.capture());
    java.util.List<String> values = bodyCaptor.getAllValues();
    String lastBody = values.get(values.size() - 1);
    Matcher matcher = Pattern.compile("\\b(\\d{6})\\b").matcher(lastBody);
    assertThat(matcher.find()).isTrue();
    return matcher.group(1);
  }

  private String resendBody() {
    return """
        {"email":"%s"}
        """.formatted(email);
  }

  private Long accountId() {
    return userAccountRepository.findByEmail(email).orElseThrow().getId();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  private static String registerBody(String email) {
    return """
        {"email":"%s","password":"%s","fullName":"Nguyen Van An","termsAccepted":true}
        """
        .formatted(email, PASSWORD);
  }

  private String loginBody(String password) {
    return """
        {"email":"%s","password":"%s"}
        """.formatted(email, password);
  }

  private String verifyBody(String otp) {
    return """
        {"email":"%s","otp":"%s"}
        """.formatted(email, otp);
  }

  private static String refreshBody(String refreshToken) {
    return """
        {"refreshToken":"%s"}
        """.formatted(refreshToken);
  }
}
