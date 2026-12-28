package com.fa26se088.filmlink.service.account.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.config.OtpProperties;
import com.fa26se088.filmlink.dto.account.request.ChangePasswordRequest;
import com.fa26se088.filmlink.dto.account.request.ForgotPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.RegisterRequest;
import com.fa26se088.filmlink.dto.account.request.ResendOtpRequest;
import com.fa26se088.filmlink.dto.account.request.ResetPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.UpdateAccountRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyEmailRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyPasswordResetOtpRequest;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse;
import com.fa26se088.filmlink.dto.account.response.PasswordResetTokenResponse;
import com.fa26se088.filmlink.dto.account.response.TokenResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.account.OtpCode;
import com.fa26se088.filmlink.entity.account.PasswordResetToken;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.OtpPurpose;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.account.UserAccountMapper;
import com.fa26se088.filmlink.repository.account.OtpCodeRepository;
import com.fa26se088.filmlink.repository.account.PasswordResetTokenRepository;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.account.event.UserAccountPasswordChangedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import com.fa26se088.filmlink.dto.account.request.CreateAdminRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(MockitoExtension.class)
class UserAccountServiceImplTest {

  private static final String EMAIL = "photographer@example.com";
  private static final String OTP = "123456";

  @Mock private UserAccountRepository userAccountRepository;
  @Mock private OtpCodeRepository otpCodeRepository;
  @Mock private PasswordResetTokenRepository passwordResetTokenRepository;
  @Mock private EmailClient emailClient;
  @Mock private AuthenticationService authenticationService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private StorageClient storageClient;

  /** BCrypt thật (strength thấp cho nhanh) để kiểm hash OTP đúng như khi chạy thật. */
  private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

  private UserAccountServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new UserAccountServiceImpl(
            userAccountRepository,
            otpCodeRepository,
            passwordResetTokenRepository,
            passwordEncoder,
            emailClient,
            authenticationService,
            new UserAccountMapper(),
            auditLogService,
            eventPublisher,
            storageClient,
            OtpProperties.defaults(),
            Clock.systemUTC());
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  // --- register (UC06, BR-01) ---

  @Test
  void register_createsPendingPhotographerAndSendsOtp() {
    when(userAccountRepository.existsByEmail(EMAIL)).thenReturn(false);

    UserAccountResponse response =
        service.register(
            new RegisterRequest("  Photographer@Example.COM ", "secret123", " Nguyen An ", "", true));

    ArgumentCaptor<UserAccount> accountCaptor = ArgumentCaptor.forClass(UserAccount.class);
    verify(userAccountRepository).saveAndFlush(accountCaptor.capture());
    UserAccount saved = accountCaptor.getValue();
    assertThat(saved.getEmail()).isEqualTo(EMAIL);
    assertThat(saved.getFullName()).isEqualTo("Nguyen An");
    assertThat(saved.getPhoneNumber()).isNull();
    assertThat(saved.getStatus()).isEqualTo(UserAccountStatus.PENDING_VERIFICATION);
    assertThat(saved.getTermsAcceptedAt()).isNotNull();
    assertThat(passwordEncoder.matches("secret123", saved.getPasswordHash())).isTrue();
    assertThat(response.email()).isEqualTo(EMAIL);

    // OTP 6 số gửi qua email; DB chỉ lưu hash, hết hạn sau 5 phút.
    ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
    verify(emailClient).send(eq(EMAIL), anyString(), bodyCaptor.capture());
    Matcher matcher = Pattern.compile("\\b(\\d{6})\\b").matcher(bodyCaptor.getValue());
    assertThat(matcher.find()).isTrue();
    String sentCode = matcher.group(1);

    ArgumentCaptor<OtpCode> otpCaptor = ArgumentCaptor.forClass(OtpCode.class);
    verify(otpCodeRepository).save(otpCaptor.capture());
    OtpCode otpCode = otpCaptor.getValue();
    assertThat(otpCode.getPurpose()).isEqualTo(OtpPurpose.EMAIL_VERIFICATION);
    assertThat(otpCode.getCodeHash()).isNotEqualTo(sentCode);
    assertThat(passwordEncoder.matches(sentCode, otpCode.getCodeHash())).isTrue();
    assertThat(otpCode.getExpiresAt())
        .isBetween(Instant.now().plus(Duration.ofMinutes(4)), Instant.now().plus(Duration.ofMinutes(5)));
  }

  /** BR-01: tài khoản tự đăng ký luôn là PHOTOGRAPHER. */
  @Test
  void register_alwaysAssignsPhotographerRole() {
    when(userAccountRepository.existsByEmail(EMAIL)).thenReturn(false);

    UserAccountResponse response =
        service.register(new RegisterRequest(EMAIL, "secret123", "Nguyen An", null, true));

    assertThat(response.role()).isEqualTo(UserAccountRole.PHOTOGRAPHER);
  }

  /** UC06: email trùng trả lỗi chung chung, không tạo tài khoản, không gửi mail. */
  @Test
  void register_duplicateEmail_rejectsWithGenericError() {
    when(userAccountRepository.existsByEmail(EMAIL)).thenReturn(true);

    assertThatThrownBy(
            () -> service.register(new RegisterRequest(EMAIL, "secret123", "Nguyen An", null, true)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.ACCOUNT_REGISTRATION_REJECTED);
    verify(userAccountRepository, never()).saveAndFlush(any());
    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  // --- verifyEmail (UC06 bước 3) ---

  @Test
  void verifyEmail_correctOtp_activatesAccountAndIssuesTokens() {
    UserAccount account = pendingAccount();
    OtpCode otpCode = otpCode(account, Instant.now().plusSeconds(60), (short) 0);
    stubLookup(account, otpCode);
    TokenResponse tokens = new TokenResponse("access", "refresh", "Bearer", 900);
    when(authenticationService.issueTokens(1L)).thenReturn(tokens);

    TokenResponse result = service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP));

    assertThat(result).isEqualTo(tokens);
    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
    assertThat(account.getEmailVerifiedAt()).isNotNull();
    assertThat(otpCode.getConsumedAt()).isNotNull();
  }

  @Test
  void verifyEmail_wrongOtp_incrementsFailedAttemptsAndReturnsMsg11() {
    UserAccount account = pendingAccount();
    OtpCode otpCode = otpCode(account, Instant.now().plusSeconds(60), (short) 2);
    stubLookup(account, otpCode);

    assertOtpInvalid(() -> service.verifyEmail(new VerifyEmailRequest(EMAIL, "000000")));
    assertThat(otpCode.getFailedAttempts()).isEqualTo((short) 3);
    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.PENDING_VERIFICATION);
    verify(authenticationService, never()).issueTokens(any());
  }

  @Test
  void verifyEmail_expiredOtp_returnsMsg11() {
    UserAccount account = pendingAccount();
    stubLookup(account, otpCode(account, Instant.now().minusSeconds(1), (short) 0));

    assertOtpInvalid(() -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.PENDING_VERIFICATION);
  }

  /** UC06: đã sai 5 lần thì mã vô hiệu, kể cả khi nhập đúng. */
  @Test
  void verifyEmail_afterFiveFailures_rejectsEvenCorrectOtp() {
    UserAccount account = pendingAccount();
    stubLookup(account, otpCode(account, Instant.now().plusSeconds(60), OtpCode.MAX_FAILED_ATTEMPTS));

    assertOtpInvalid(() -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.PENDING_VERIFICATION);
  }

  @Test
  void verifyEmail_accountAlreadyActive_returnsMsg11() {
    UserAccount account = pendingAccount();
    account.setStatus(UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

    assertOtpInvalid(() -> service.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)));
  }

  // --- resendOtp (UC06, UH-36, MSG12) ---

  /**
   * Yêu cầu gửi lại hợp lệ: đã qua ≥ 60 giây và chưa quá 3 lần / 15 phút.
   * Mã cũ bị vô hiệu hoá và mã mới được gửi qua email.
   */
  @Test
  void resendOtp_validRequest_invalidatesOldOtpsAndSendsNewOne() {
    UserAccount account = pendingAccount();
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    OtpCode previousOtp = otpCode(account, Instant.now().plusSeconds(180), (short) 0);
    ReflectionTestUtils.setField(previousOtp, "createdAt", Instant.now().minusSeconds(70));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            1L, OtpPurpose.EMAIL_VERIFICATION))
        .thenReturn(Optional.of(previousOtp));

    when(otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            eq(1L), eq(OtpPurpose.EMAIL_VERIFICATION), any(Instant.class)))
        .thenReturn(1L);

    service.resendOtp(new ResendOtpRequest(EMAIL));

    // Vô hiệu hoá mã cũ
    verify(otpCodeRepository).invalidateAllUnconsumed(eq(1L), eq(OtpPurpose.EMAIL_VERIFICATION), any(Instant.class));
    // Lưu mã mới
    verify(otpCodeRepository).save(any(OtpCode.class));
    // Gửi email mã mới
    verify(emailClient).send(eq(EMAIL), eq("FilmLink - Mã xác thực email"), anyString());
  }

  /**
   * UH-36: gửi lại quá nhanh (< 60 giây) → 429 ACCOUNT_OTP_RESEND_TOO_FAST (MSG12).
   */
  @Test
  void resendOtp_tooFast_throwsAccountOtpResendTooFast() {
    UserAccount account = pendingAccount();
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    OtpCode recentOtp = otpCode(account, Instant.now().plusSeconds(250), (short) 0);
    ReflectionTestUtils.setField(recentOtp, "createdAt", Instant.now().minusSeconds(30)); // 30s trước (< 60s)
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            1L, OtpPurpose.EMAIL_VERIFICATION))
        .thenReturn(Optional.of(recentOtp));

    assertThatThrownBy(() -> service.resendOtp(new ResendOtpRequest(EMAIL)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_OTP_RESEND_TOO_FAST);
              assertThat(ex.getErrorCode().getMessageCode()).isEqualTo("MSG12");
            });

    verify(otpCodeRepository, never()).invalidateAllUnconsumed(any(), any(), any());
    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(any(), any(), any());
  }

  /**
   * UH-36: gửi lại quá 3 lần trong 15 phút → 429 ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED (MSG12).
   */
  @Test
  void resendOtp_limitExceeded_throwsAccountOtpResendLimitExceeded() {
    UserAccount account = pendingAccount();
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    OtpCode previousOtp = otpCode(account, Instant.now().plusSeconds(180), (short) 0);
    ReflectionTestUtils.setField(previousOtp, "createdAt", Instant.now().minusSeconds(70));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            1L, OtpPurpose.EMAIL_VERIFICATION))
        .thenReturn(Optional.of(previousOtp));

    when(otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            eq(1L), eq(OtpPurpose.EMAIL_VERIFICATION), any(Instant.class)))
        .thenReturn(3L); // Đã có 3 mã trong 15 phút

    assertThatThrownBy(() -> service.resendOtp(new ResendOtpRequest(EMAIL)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED);
              assertThat(ex.getErrorCode().getMessageCode()).isEqualTo("MSG12");
            });

    verify(otpCodeRepository, never()).invalidateAllUnconsumed(any(), any(), any());
    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(any(), any(), any());
  }

  @Test
  void resendOtp_accountNotFound_throwsResourceNotFound() {
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.resendOtp(new ResendOtpRequest(EMAIL)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));

    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(any(), any(), any());
  }

  @Test
  void resendOtp_accountAlreadyActive_throwsBusinessRuleViolation() {
    UserAccount account = pendingAccount();
    account.setStatus(UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    assertThatThrownBy(() -> service.resendOtp(new ResendOtpRequest(EMAIL)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));

    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(any(), any(), any());
  }

  private void stubLookup(UserAccount account, OtpCode otpCode) {
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            1L, OtpPurpose.EMAIL_VERIFICATION))
        .thenReturn(Optional.of(otpCode));
  }

  private static void assertOtpInvalid(ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
              assertThat(ex.getErrorCode().getMessageCode()).isEqualTo("MSG11");
            });
  }

  // --- createAdmin ---

  @Test
  void createAdmin_success() {
    String adminEmail = "admin@example.com";
    when(userAccountRepository.existsByEmail(adminEmail)).thenReturn(false);

    UserAccountResponse response =
        service.createAdmin(
            new CreateAdminRequest(" Admin@Example.COM ", "secretAdmin1", "  Admin User ", "0901234567"));

    ArgumentCaptor<UserAccount> accountCaptor = ArgumentCaptor.forClass(UserAccount.class);
    verify(userAccountRepository).saveAndFlush(accountCaptor.capture());
    UserAccount saved = accountCaptor.getValue();

    assertThat(saved.getEmail()).isEqualTo(adminEmail);
    assertThat(saved.getFullName()).isEqualTo("Admin User");
    assertThat(saved.getPhoneNumber()).isEqualTo("0901234567");
    assertThat(saved.getRole()).isEqualTo(UserAccountRole.ADMIN);
    assertThat(saved.getStatus()).isEqualTo(UserAccountStatus.ACTIVE);
    assertThat(saved.getEmailVerifiedAt()).isNotNull();
    assertThat(saved.getTermsAcceptedAt()).isNotNull();
    assertThat(passwordEncoder.matches("secretAdmin1", saved.getPasswordHash())).isTrue();

    ArgumentCaptor<AuditEntry> auditCaptor = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(auditCaptor.capture());
    AuditEntry entry = auditCaptor.getValue();
    assertThat(entry.action()).isEqualTo(AuditAction.ACCOUNT_ADMIN_CREATED);

    assertThat(response.email()).isEqualTo(adminEmail);
    assertThat(response.role()).isEqualTo(UserAccountRole.ADMIN);
    assertThat(response.status()).isEqualTo(UserAccountStatus.ACTIVE);
  }

  @Test
  void createAdmin_duplicateEmail_throwsConflictException() {
    String adminEmail = "existing@example.com";
    when(userAccountRepository.existsByEmail(adminEmail)).thenReturn(true);

    assertThatThrownBy(
            () ->
                service.createAdmin(
                    new CreateAdminRequest(adminEmail, "secretAdmin1", "Admin User", null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS));

    verify(userAccountRepository, never()).saveAndFlush(any());
    verify(auditLogService, never()).recordSuccess(any());
  }

  @Test
  void createAdmin_fullNameTooShort_throwsValidationException() {
    assertThatThrownBy(
            () ->
                service.createAdmin(
                    new CreateAdminRequest("admin@example.com", "secretAdmin1", " A ", null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));

    verify(userAccountRepository, never()).saveAndFlush(any());
  }

  @Test
  void createAdmin_dataIntegrityViolation_throwsConflictException() {
    String adminEmail = "race@example.com";
    when(userAccountRepository.existsByEmail(adminEmail)).thenReturn(false);
    when(userAccountRepository.saveAndFlush(any()))
        .thenThrow(new DataIntegrityViolationException("duplicate key"));

    assertThatThrownBy(
            () ->
                service.createAdmin(
                    new CreateAdminRequest(adminEmail, "secretAdmin1", "Admin User", null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS));
  }

  private static UserAccount pendingAccount() {
    UserAccount account = new UserAccount();
    ReflectionTestUtils.setField(account, "id", 1L);
    account.setEmail(EMAIL);
    account.setRole(UserAccountRole.PHOTOGRAPHER);
    account.setStatus(UserAccountStatus.PENDING_VERIFICATION);
    return account;
  }

  private OtpCode otpCode(UserAccount account, Instant expiresAt, short failedAttempts) {
    OtpCode otpCode = new OtpCode();
    otpCode.setUserAccount(account);
    otpCode.setPurpose(OtpPurpose.EMAIL_VERIFICATION);
    otpCode.setCodeHash(passwordEncoder.encode(OTP));
    otpCode.setExpiresAt(expiresAt);
    otpCode.setFailedAttempts(failedAttempts);
    return otpCode;
  }

  // --- changePassword (UC02) ---

  @Test
  void changePassword_success_updatesHashRevokesTokensPublishesEventAndRecordsAudit() {
    UserAccount account = activeAccount("oldSecret123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    service.changePassword(1L, new ChangePasswordRequest("oldSecret123", "newSecret456"));

    assertThat(passwordEncoder.matches("newSecret456", account.getPasswordHash())).isTrue();
    verify(userAccountRepository).saveAndFlush(account);
    verify(authenticationService).revokeAllTokens(1L);

    // Không gọi emailClient trực tiếp (trừ OTP), mà phát ApplicationEvent cho domain notification
    verify(eventPublisher)
        .publishEvent(
            eq(new UserAccountPasswordChangedEvent(account.getId(), EMAIL, account.getFullName())));
    verify(emailClient, never()).send(anyString(), anyString(), anyString());

    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.ACCOUNT_PASSWORD_CHANGED
                        && entry.targetType() == AuditTargetType.USER_ACCOUNT
                        && entry.targetId().equals(1L)
                        && entry.before() == null
                        && entry.after() == null));
  }

  @Test
  void changePassword_accountMustChangePassword_clearsFlag() {
    UserAccount account = activeAccount("TempPass123!");
    account.setRole(UserAccountRole.FILM_LAB_OWNER);
    account.setMustChangePassword(true);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    service.changePassword(1L, new ChangePasswordRequest("TempPass123!", "NewSecret456"));

    assertThat(account.isMustChangePassword()).isFalse();
    verify(userAccountRepository).saveAndFlush(account);
  }

  // --- getNotificationPreference (UC04, R4) ---

  @Test
  void getNotificationPreference_found_returnsPreference() {
    UserAccount account = activeAccount("secret");
    account.setEmailNotificationEnabled(true);
    account.setInAppNotificationEnabled(false);
    account.setPushNotificationEnabled(true);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    Optional<com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse> result =
        service.getNotificationPreference(1L);

    assertThat(result).isPresent();
    var pref = result.get();
    assertThat(pref.accountId()).isEqualTo(account.getId());
    assertThat(pref.email()).isEqualTo(EMAIL);
    assertThat(pref.fullName()).isEqualTo("Nguyen Van A");
    assertThat(pref.emailNotificationEnabled()).isTrue();
    assertThat(pref.inAppNotificationEnabled()).isFalse();
    assertThat(pref.pushNotificationEnabled()).isTrue();
    assertThat(pref.active()).isTrue();
  }

  @Test
  void getNotificationPreference_notFound_returnsEmpty() {
    when(userAccountRepository.findById(99L)).thenReturn(Optional.empty());

    Optional<com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse> result =
        service.getNotificationPreference(99L);

    assertThat(result).isEmpty();
  }

  @Test
  void getNotificationPreference_nullId_returnsEmpty() {
    Optional<com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse> result =
        service.getNotificationPreference(null);

    assertThat(result).isEmpty();
  }

  @Test
  void changePassword_wrongOldPassword_recordsFailureAuditAndThrows() {
    UserAccount account = activeAccount("oldSecret123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    assertThatThrownBy(
            () ->
                service.changePassword(
                    1L, new ChangePasswordRequest("wrongPassword99", "newSecret456")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_OLD_PASSWORD_INVALID));

    verify(auditLogService)
        .recordFailure(
            argThat(
                entry ->
                    entry.action() == AuditAction.ACCOUNT_PASSWORD_CHANGED
                        && entry.targetType() == AuditTargetType.USER_ACCOUNT
                        && entry.targetId().equals(1L)));
    verify(authenticationService, never()).revokeAllTokens(any());
    verify(emailClient, never()).send(any(), any(), any());
    verify(userAccountRepository, never()).save(any());
  }

  @Test
  void changePassword_newPasswordSameAsOld_throwsException() {
    UserAccount account = activeAccount("sameSecret123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    assertThatThrownBy(
            () ->
                service.changePassword(
                    1L, new ChangePasswordRequest("sameSecret123", "sameSecret123")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_NEW_PASSWORD_SAME_AS_OLD));

    verify(authenticationService, never()).revokeAllTokens(any());
    verify(emailClient, never()).send(any(), any(), any());
    verify(userAccountRepository, never()).save(any());
  }

  @Test
  void changePassword_accountNotFoundOrInactive_throwsNotFound() {
    when(userAccountRepository.findById(1L)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.changePassword(
                    1L, new ChangePasswordRequest("oldSecret123", "newSecret456")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));

    verify(auditLogService, never()).recordFailure(any());
    verify(auditLogService, never()).recordSuccess(any());
    verify(authenticationService, never()).revokeAllTokens(any());
  }

  private UserAccount activeAccount(String rawPassword) {
    UserAccount account = new UserAccount();
    ReflectionTestUtils.setField(account, "id", 1L);
    account.setEmail(EMAIL);
    account.setFullName("Nguyen Van A");
    account.setPasswordHash(passwordEncoder.encode(rawPassword));
    account.setRole(UserAccountRole.PHOTOGRAPHER);
    account.setStatus(UserAccountStatus.ACTIVE);
    return account;
  }

  // ---------------------------------------------------------------------------
  // purgeUnverifiedAccounts — UC06 / FND-03
  // ---------------------------------------------------------------------------

  @Test
  void purgeUnverifiedAccounts_whenRecordsExist_deletesAndAudits() {
    // Arrange: repository trả về 3 bản ghi cần xoá, bulk-delete xoá 3
    when(userAccountRepository.countByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(3L);
    when(userAccountRepository.deleteByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(3);

    // Act
    service.purgeUnverifiedAccounts();

    // Assert: xoá được gọi đúng 1 lần với status PENDING_VERIFICATION
    verify(userAccountRepository)
        .deleteByStatusAndCreatedAtBefore(eq(UserAccountStatus.PENDING_VERIFICATION), any());

    // Assert: audit SUCCESS ghi đúng action ACCOUNT_UNVERIFIED_PURGED
    ArgumentCaptor<AuditEntry> auditCaptor = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(auditCaptor.capture());
    AuditEntry entry = auditCaptor.getValue();
    assertThat(entry.action()).isEqualTo(AuditAction.ACCOUNT_UNVERIFIED_PURGED);
    assertThat(entry.targetType()).isEqualTo(AuditTargetType.USER_ACCOUNT);
    assertThat(entry.targetId()).isNull(); // batch, không có targetId cụ thể
    assertThat(entry.reason()).contains("3");
  }

  @Test
  void purgeUnverifiedAccounts_whenNoRecords_skipsDeleteAndAudit() {
    // Arrange: không có bản ghi nào cần xoá (idempotent — đã xoá rồi hoặc chưa có)
    when(userAccountRepository.countByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(0L);

    // Act
    service.purgeUnverifiedAccounts();

    // Assert: bulk-delete KHÔNG được gọi khi count = 0
    verify(userAccountRepository, never())
        .deleteByStatusAndCreatedAtBefore(any(), any());

    // Assert: audit KHÔNG được ghi khi không có gì để xoá
    verify(auditLogService, never()).recordSuccess(any());
  }

  @Test
  void purgeUnverifiedAccounts_idempotent_runAgainAfterDeletion() {
    // Arrange: lần đầu chạy xoá 2 bản ghi; lần hai count = 0 (idempotent)
    when(userAccountRepository.countByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(2L)
        .thenReturn(0L);
    when(userAccountRepository.deleteByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(2);

    // Act: chạy job 2 lần
    service.purgeUnverifiedAccounts();
    service.purgeUnverifiedAccounts();

    // Assert: delete chỉ được gọi 1 lần (lần 2 count=0 nên skip)
    verify(userAccountRepository)
        .deleteByStatusAndCreatedAtBefore(eq(UserAccountStatus.PENDING_VERIFICATION), any());
    // Audit cũng chỉ 1 lần
    verify(auditLogService).recordSuccess(any());
  }

  @Test
  void purgeUnverifiedAccounts_onlyDeletesPendingVerification() {
    // Chứng minh query luôn truyền đúng status PENDING_VERIFICATION (không xoá ACTIVE)
    when(userAccountRepository.countByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(1L);
    when(userAccountRepository.deleteByStatusAndCreatedAtBefore(
            eq(UserAccountStatus.PENDING_VERIFICATION), any()))
        .thenReturn(1);

    service.purgeUnverifiedAccounts();

    // Verify: count và delete chỉ nhận đúng PENDING_VERIFICATION — không bao giờ ACTIVE
    verify(userAccountRepository)
        .countByStatusAndCreatedAtBefore(eq(UserAccountStatus.PENDING_VERIFICATION), any());
    verify(userAccountRepository)
        .deleteByStatusAndCreatedAtBefore(eq(UserAccountStatus.PENDING_VERIFICATION), any());
    verify(userAccountRepository, never())
        .deleteByStatusAndCreatedAtBefore(eq(UserAccountStatus.ACTIVE), any());
  }

  // --- SCR-03: Forgot Password Flow (SCR-03, UC02) ---

  @Test
  void forgotPassword_existingActiveUser_generatesOtpAndSendsEmail() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            account.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.empty());
    when(otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            eq(account.getId()), eq(OtpPurpose.PASSWORD_RESET), any()))
        .thenReturn(0L);

    service.forgotPassword(new ForgotPasswordRequest(EMAIL));

    ArgumentCaptor<OtpCode> otpCaptor = ArgumentCaptor.forClass(OtpCode.class);
    verify(otpCodeRepository).save(otpCaptor.capture());
    OtpCode saved = otpCaptor.getValue();
    assertThat(saved.getPurpose()).isEqualTo(OtpPurpose.PASSWORD_RESET);
    assertThat(saved.getUserAccount()).isEqualTo(account);
    assertThat(saved.getExpiresAt()).isNotNull();

    // Verify gửi OTP qua EmailClient (ngoại lệ trừ OTP)
    verify(emailClient).send(eq(EMAIL), eq("FilmLink - Đặt lại mật khẩu"), anyString());
  }

  @Test
  void forgotPassword_nonExistingUser_doesNothingAndSucceeds() {
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.empty());

    // Không ném lỗi, không tiết lộ email có tồn tại
    service.forgotPassword(new ForgotPasswordRequest(EMAIL));

    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void forgotPassword_pendingUser_returns204AndSendsVerificationReminder() {
    UserAccount account = pendingAccount();
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    service.forgotPassword(new ForgotPasswordRequest(EMAIL));

    verify(otpCodeRepository, never()).save(any());
    verify(emailClient)
        .send(eq(EMAIL), eq("FilmLink - Tài khoản chưa xác thực email"), anyString());
  }

  @Test
  void forgotPassword_lockedUser_doesNothingAndSucceeds() {
    UserAccount account = activeAccount("password123");
    account.setStatus(UserAccountStatus.LOCKED);
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    service.forgotPassword(new ForgotPasswordRequest(EMAIL));

    verify(otpCodeRepository, never()).save(any());
    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void forgotPassword_resendTooFast_throws() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));

    OtpCode recentOtp = new OtpCode();
    // BaseEntity.createdAt được Spring Data JPA quản lý, không có setter → dùng reflection
    ReflectionTestUtils.setField(recentOtp, "createdAt", Instant.now().minusSeconds(30));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            account.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.of(recentOtp));

    assertThatThrownBy(() -> service.forgotPassword(new ForgotPasswordRequest(EMAIL)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_RESEND_TOO_FAST);

    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void forgotPassword_exceedWindowLimit_throws() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(account));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            account.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.empty());
    when(otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            eq(account.getId()), eq(OtpPurpose.PASSWORD_RESET), any()))
        .thenReturn(3L); // đã gửi 3 lần trong 15 phút

    assertThatThrownBy(() -> service.forgotPassword(new ForgotPasswordRequest(EMAIL)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED);

    verify(emailClient, never()).send(anyString(), anyString(), anyString());
  }

  @Test
  void verifyPasswordResetOtp_validOtp_consumesOtpAndReturnsResetToken() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

    OtpCode validOtp = new OtpCode();
    validOtp.setUserAccount(account);
    validOtp.setPurpose(OtpPurpose.PASSWORD_RESET);
    validOtp.setCodeHash(passwordEncoder.encode(OTP));
    validOtp.setExpiresAt(Instant.now().plusSeconds(300));
    validOtp.setFailedAttempts((short) 0);

    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            account.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.of(validOtp));

    PasswordResetTokenResponse response =
        service.verifyPasswordResetOtp(new VerifyPasswordResetOtpRequest(EMAIL, OTP));

    assertThat(response.resetToken()).isNotBlank().hasSize(43);
    assertThat(validOtp.getConsumedAt()).isNotNull();
    verify(passwordResetTokenRepository).invalidateAllActiveByAccountId(eq(account.getId()), any());
    verify(passwordResetTokenRepository).save(any(PasswordResetToken.class));
  }

  @Test
  void verifyPasswordResetOtp_invalidOtp_incrementsFailedAttemptsAndThrows() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

    OtpCode validOtp = new OtpCode();
    validOtp.setUserAccount(account);
    validOtp.setPurpose(OtpPurpose.PASSWORD_RESET);
    validOtp.setCodeHash(passwordEncoder.encode("999999")); // hash của mã khác
    validOtp.setExpiresAt(Instant.now().plusSeconds(300));
    validOtp.setFailedAttempts((short) 0);

    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            account.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.of(validOtp));

    assertThatThrownBy(
            () -> service.verifyPasswordResetOtp(new VerifyPasswordResetOtpRequest(EMAIL, OTP)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);

    assertThat(validOtp.getFailedAttempts()).isEqualTo((short) 1);
    assertThat(validOtp.getConsumedAt()).isNull();
  }

  @Test
  void verifyPasswordResetOtp_nonExistingOrInactiveUser_throwsAccountOtpInvalid() {
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> service.verifyPasswordResetOtp(new VerifyPasswordResetOtpRequest(EMAIL, OTP)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
  }

  @Test
  void resetPassword_validToken_updatesPasswordRevokesTokensPublishesEventAndRecordsAudit() {
    UserAccount account = activeAccount("oldPassword123");
    PasswordResetToken resetToken = usableResetToken(account);
    when(passwordResetTokenRepository.findByTokenHashForUpdate(anyString()))
        .thenReturn(Optional.of(resetToken));

    service.resetPassword(new ResetPasswordRequest("valid-token", "newPassword456"));

    assertThat(passwordEncoder.matches("newPassword456", account.getPasswordHash())).isTrue();
    assertThat(resetToken.getConsumedAt()).isNotNull();
    assertThat(account.getTokenVersion()).isEqualTo(1);
    verify(userAccountRepository).saveAndFlush(account);

    // Thu hồi refresh token, OTP và reset token cũ
    verify(authenticationService).revokeAllTokens(1L);
    verify(otpCodeRepository).invalidateAllUnconsumedByAccountId(eq(1L), any());
    verify(passwordResetTokenRepository).invalidateAllActiveByAccountId(eq(1L), any());

    // Phát sự kiện cảnh báo bảo mật
    verify(eventPublisher)
        .publishEvent(
            eq(new UserAccountPasswordChangedEvent(1L, EMAIL, account.getFullName())));

    // Ghi audit log ACCOUNT_PASSWORD_RESET
    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.ACCOUNT_PASSWORD_RESET
                        && entry.targetType() == AuditTargetType.USER_ACCOUNT
                        && entry.targetId().equals(1L)));
  }

  @Test
  void resetPassword_accountMustChangePassword_clearsFlag() {
    UserAccount account = activeAccount("TempPass123!");
    account.setRole(UserAccountRole.FILM_LAB_OWNER);
    account.setMustChangePassword(true);
    PasswordResetToken resetToken = usableResetToken(account);
    when(passwordResetTokenRepository.findByTokenHashForUpdate(anyString()))
        .thenReturn(Optional.of(resetToken));

    service.resetPassword(new ResetPasswordRequest("valid-token", "newPassword456"));

    assertThat(account.isMustChangePassword()).isFalse();
    verify(userAccountRepository).saveAndFlush(account);
  }

  @Test
  void resetPassword_sameAsOldPassword_throws() {
    UserAccount account = activeAccount("currentSecret123");
    PasswordResetToken resetToken = usableResetToken(account);
    when(passwordResetTokenRepository.findByTokenHashForUpdate(anyString()))
        .thenReturn(Optional.of(resetToken));

    assertThatThrownBy(
            () -> service.resetPassword(new ResetPasswordRequest("valid-token", "currentSecret123")))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_NEW_PASSWORD_SAME_AS_OLD);
  }

  @Test
  void resetPassword_invalidToken_throws() {
    when(passwordResetTokenRepository.findByTokenHashForUpdate(anyString()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> service.resetPassword(new ResetPasswordRequest("invalid-token", "newPassword456")))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
  }

  private PasswordResetToken usableResetToken(UserAccount account) {
    PasswordResetToken token = new PasswordResetToken();
    token.setUserAccount(account);
    token.setTokenHash("0".repeat(64));
    token.setCreatedAt(Instant.now().minusSeconds(60));
    token.setExpiresAt(Instant.now().plusSeconds(600));
    return token;
  }

  @Test
  @DisplayName("Wave OTP-1: fixed-Clock boundary (-1s, 0s, +1s) cho verifyEmail, verifyPasswordResetOtp, resetPassword")
  void fixedClock_otpAndResetTokenExpiryBoundaries() {
    Instant expiresAt = Instant.parse("2026-12-25T10:05:00Z");

    // 1. verifyEmail: -1s thành công; 0s và +1s trả 422 MSG11 không tăng failed_attempts
    UserAccount pending = pendingAccount();
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(pending));
    when(authenticationService.issueTokens(pending.getId()))
        .thenReturn(new TokenResponse("a", "r", "Bearer", 900, false));

    OtpCode emailOtp0s = new OtpCode();
    emailOtp0s.setUserAccount(pending);
    emailOtp0s.setPurpose(OtpPurpose.EMAIL_VERIFICATION);
    emailOtp0s.setCodeHash(passwordEncoder.encode(OTP));
    emailOtp0s.setExpiresAt(expiresAt);
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            pending.getId(), OtpPurpose.EMAIL_VERIFICATION))
        .thenReturn(Optional.of(emailOtp0s));

    UserAccountServiceImpl atZero = serviceWithFixedClock(expiresAt);
    assertThatThrownBy(() -> atZero.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
    assertThat(emailOtp0s.getFailedAttempts()).isEqualTo((short) 0);

    UserAccountServiceImpl atPlusOne = serviceWithFixedClock(expiresAt.plusSeconds(1));
    assertThatThrownBy(() -> atPlusOne.verifyEmail(new VerifyEmailRequest(EMAIL, OTP)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
    assertThat(emailOtp0s.getFailedAttempts()).isEqualTo((short) 0);

    UserAccountServiceImpl atMinusOne = serviceWithFixedClock(expiresAt.minusSeconds(1));
    assertThat(atMinusOne.verifyEmail(new VerifyEmailRequest(EMAIL, OTP))).isNotNull();

    // 2. verifyPasswordResetOtp: 0s và +1s trả 422; -1s thành công
    UserAccount active = activeAccount("OldPass123");
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(active));
    OtpCode resetOtp = new OtpCode();
    resetOtp.setUserAccount(active);
    resetOtp.setPurpose(OtpPurpose.PASSWORD_RESET);
    resetOtp.setCodeHash(passwordEncoder.encode(OTP));
    resetOtp.setExpiresAt(expiresAt);
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            active.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.of(resetOtp));

    assertThatThrownBy(() -> atZero.verifyPasswordResetOtp(new VerifyPasswordResetOtpRequest(EMAIL, OTP)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
    assertThat(resetOtp.getFailedAttempts()).isEqualTo((short) 0);
    assertThat(atMinusOne.verifyPasswordResetOtp(new VerifyPasswordResetOtpRequest(EMAIL, OTP)).resetToken())
        .isNotBlank();

    // 3. resetPassword: 0s và +1s trả 422; -1s thành công
    PasswordResetToken prt = new PasswordResetToken();
    prt.setUserAccount(active);
    prt.setTokenHash("a".repeat(64));
    prt.setCreatedAt(expiresAt.minusSeconds(900));
    prt.setExpiresAt(expiresAt);
    when(passwordResetTokenRepository.findByTokenHashForUpdate(anyString()))
        .thenReturn(Optional.of(prt));

    assertThatThrownBy(() -> atZero.resetPassword(new ResetPasswordRequest("tok", "NewPass456")))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
    assertThatThrownBy(() -> atPlusOne.resetPassword(new ResetPasswordRequest("tok", "NewPass456")))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_OTP_INVALID);
    atMinusOne.resetPassword(new ResetPasswordRequest("tok", "NewPass456"));
    assertThat(prt.getConsumedAt()).isEqualTo(expiresAt.minusSeconds(1));
  }

  @Test
  @DisplayName("Wave OTP-1 (AUD-06): resendOtp với PASSWORD_RESET gửi OTP PASSWORD_RESET và vô hiệu hoá mã cũ")
  void resendOtp_passwordResetPurpose_sendsPasswordResetOtp() {
    UserAccount active = activeAccount("OldPass123");
    when(userAccountRepository.findByEmailForUpdate(EMAIL)).thenReturn(Optional.of(active));
    when(otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
            active.getId(), OtpPurpose.PASSWORD_RESET))
        .thenReturn(Optional.empty());
    when(otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            eq(active.getId()), eq(OtpPurpose.PASSWORD_RESET), any()))
        .thenReturn(0L);

    service.resendOtp(new ResendOtpRequest(EMAIL, OtpPurpose.PASSWORD_RESET));

    verify(otpCodeRepository).invalidateAllUnconsumed(eq(active.getId()), eq(OtpPurpose.PASSWORD_RESET), any());
    ArgumentCaptor<OtpCode> otpCaptor = ArgumentCaptor.forClass(OtpCode.class);
    verify(otpCodeRepository).save(otpCaptor.capture());
    assertThat(otpCaptor.getValue().getPurpose()).isEqualTo(OtpPurpose.PASSWORD_RESET);
    verify(emailClient).send(eq(EMAIL), eq("FilmLink - Đặt lại mật khẩu"), anyString());
  }

  @Test
  @DisplayName("Wave OTP-1 (AUD-09): cleanupExpiredOtpsAndResetTokens chỉ xoá bản ghi cũ hết hạn/tiêu thụ và ghi audit")
  void cleanupExpiredOtpsAndResetTokens_deletesAndAudits() {
    Instant now = Instant.parse("2026-12-25T02:30:00Z");
    UserAccountServiceImpl fixed = serviceWithFixedClock(now);
    when(otpCodeRepository.deleteOldInactive(now.minus(Duration.ofDays(7)), now)).thenReturn(4);
    when(passwordResetTokenRepository.deleteOldInactive(now.minus(Duration.ofDays(7)), now)).thenReturn(2);

    int total = fixed.cleanupExpiredOtpsAndResetTokens();

    assertThat(total).isEqualTo(6);
    verify(auditLogService).recordSuccess(argThat(e -> e.action() == AuditAction.ACCOUNT_OTP_PURGED));
  }

  private UserAccountServiceImpl serviceWithFixedClock(Instant fixedInstant) {
    return new UserAccountServiceImpl(
        userAccountRepository,
        otpCodeRepository,
        passwordResetTokenRepository,
        passwordEncoder,
        emailClient,
        authenticationService,
        new UserAccountMapper(),
        auditLogService,
        eventPublisher,
        storageClient,
        OtpProperties.defaults(),
        Clock.fixed(fixedInstant, ZoneOffset.UTC));
  }

  // ---------------------------------------------------------------------------
  // ACC-09: Quản lý thông tin tài khoản (RUD)
  // ---------------------------------------------------------------------------

  private final AuthenticatedAccount adminAuth =
      new AuthenticatedAccount(999L, "admin@example.com", UserAccountRole.ADMIN);
  private final AuthenticatedAccount selfAuth =
      new AuthenticatedAccount(1L, EMAIL, UserAccountRole.PHOTOGRAPHER);
  private final AuthenticatedAccount otherAuth =
      new AuthenticatedAccount(2L, "other@example.com", UserAccountRole.PHOTOGRAPHER);

  // --- getAccountById ---

  @Test
  void getAccountById_byAdmin_success() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getAccountById(1L, adminAuth);

    assertThat(response).isNotNull();
    assertThat(response.id()).isEqualTo(1L);
    assertThat(response.email()).isEqualTo(EMAIL);
    assertThat(response.fullName()).isEqualTo("Nguyen Van A");
  }

  @Test
  void getAccountById_bySelf_success() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getAccountById(1L, selfAuth);

    assertThat(response).isNotNull();
    assertThat(response.id()).isEqualTo(1L);
    assertThat(response.email()).isEqualTo(EMAIL);
    assertThat(response.mustChangePassword()).isFalse();
  }

  @Test
  void getAccountById_bySelf_exposesMustChangePasswordTrue() {
    UserAccount account = activeAccount("TempPass123!");
    account.setRole(UserAccountRole.FILM_LAB_OWNER);
    account.setMustChangePassword(true);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getAccountById(1L, selfAuth);

    assertThat(response.mustChangePassword()).isTrue();
  }

  @Test
  void getAccountById_byOtherNonAdmin_throwsAccessDenied() {
    assertThatThrownBy(() -> service.getAccountById(1L, otherAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    verify(userAccountRepository, never()).findById(any());
  }

  @Test
  void getAccountById_unauthenticated_throwsAuthenticationRequired() {
    assertThatThrownBy(() -> service.getAccountById(1L, null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AUTHENTICATION_REQUIRED));
    verify(userAccountRepository, never()).findById(any());
  }

  @Test
  void getAccountById_notFound_throwsResourceNotFound() {
    when(userAccountRepository.findById(1L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getAccountById(1L, adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
  }

  // --- getAccountByEmail ---

  @Test
  void getAccountByEmail_byAdmin_success() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getAccountByEmail("  " + EMAIL + " ", adminAuth);

    assertThat(response).isNotNull();
    assertThat(response.email()).isEqualTo(EMAIL);
    verify(userAccountRepository).findByEmail(EMAIL);
  }

  @Test
  void getAccountByEmail_bySelf_success() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getAccountByEmail(EMAIL, selfAuth);

    assertThat(response).isNotNull();
    assertThat(response.email()).isEqualTo(EMAIL);
  }

  @Test
  void getAccountByEmail_byOtherNonAdmin_throwsAccessDenied() {
    assertThatThrownBy(() -> service.getAccountByEmail(EMAIL, otherAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    verify(userAccountRepository, never()).findByEmail(any());
  }

  @Test
  void getAccountByEmail_blankEmail_throwsValidationError() {
    assertThatThrownBy(() -> service.getAccountByEmail("   ", adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    verify(userAccountRepository, never()).findByEmail(any());
  }

  @Test
  void getAccountByEmail_notFound_throwsResourceNotFound() {
    when(userAccountRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getAccountByEmail(EMAIL, adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
  }

  // --- avatar (ACC-09, SCR-05) ---

  private static final String OLD_AVATAR = "avatar/2026/11/00000000-0000-0000-0000-000000000001.png";
  private static final String NEW_AVATAR = "avatar/2026/12/00000000-0000-0000-0000-000000000002.png";
  private static final URI AVATAR_URL = URI.create("https://storage.test/avatar.png?sig=abc");

  private UserAccount accountWithAvatar(String blobKey) {
    UserAccount account = activeAccount("password123");
    account.setAvatarBlobKey(blobKey);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));
    return account;
  }

  private static void completeTransaction(int status) {
    for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
      if (status == TransactionSynchronization.STATUS_COMMITTED) {
        sync.afterCommit();
      }
      sync.afterCompletion(status);
    }
  }

  private UserAccountResponse uploadNewAvatar() {
    when(storageClient.upload(eq(StoragePurpose.AVATAR), eq("me.png"), any(), eq(3L)))
        .thenReturn(NEW_AVATAR);
    when(storageClient.signedUrl(NEW_AVATAR)).thenReturn(AVATAR_URL);
    when(userAccountRepository.saveAndFlush(any(UserAccount.class)))
        .thenAnswer(i -> i.getArgument(0));
    return service.updateAvatar(
        1L, new MockMultipartFile("file", "me.png", "image/png", new byte[] {1, 2, 3}));
  }

  @Test
  @DisplayName("ACC-09 đổi avatar: trả link mới, chỉ xoá ảnh cũ sau khi commit")
  void updateAvatar_committed_deletesOldBlob() {
    UserAccount account = accountWithAvatar(OLD_AVATAR);

    UserAccountResponse response = uploadNewAvatar();

    assertThat(account.getAvatarBlobKey()).isEqualTo(NEW_AVATAR);
    assertThat(response.avatarUrl()).isEqualTo(AVATAR_URL);
    verify(storageClient, never()).delete(any());

    completeTransaction(TransactionSynchronization.STATUS_COMMITTED);
    verify(storageClient).delete(OLD_AVATAR);
    verify(storageClient, never()).delete(NEW_AVATAR);
  }

  @Test
  @DisplayName("ACC-09 đổi avatar bị rollback: xoá ảnh vừa tải lên, giữ ảnh cũ")
  void updateAvatar_rolledBack_deletesNewBlob() {
    accountWithAvatar(OLD_AVATAR);

    uploadNewAvatar();
    completeTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

    verify(storageClient).delete(NEW_AVATAR);
    verify(storageClient, never()).delete(OLD_AVATAR);
  }

  @Test
  @DisplayName("ACC-09 tài khoản đã vô hiệu hoá không đổi được avatar")
  void updateAvatar_inactiveAccount_rejected() {
    accountWithAvatar(null).setStatus(UserAccountStatus.INACTIVE);
    MockMultipartFile file = new MockMultipartFile("file", new byte[] {1});

    assertThatThrownBy(() -> service.updateAvatar(1L, file))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
    verify(storageClient, never()).upload(any(), any(), any(), eq(1L));
  }

  @Test
  @DisplayName("ACC-09 gỡ avatar: xoá key trong DB rồi xoá file")
  void deleteAvatar_removesKeyAndBlob() {
    UserAccount account = accountWithAvatar(OLD_AVATAR);
    when(userAccountRepository.save(account)).thenReturn(account);

    service.deleteAvatar(1L);
    completeTransaction(TransactionSynchronization.STATUS_COMMITTED);

    assertThat(account.getAvatarBlobKey()).isNull();
    verify(storageClient).delete(OLD_AVATAR);
  }

  @Test
  @DisplayName("NFR-PRI-02 không nhận blob key tuỳ ý (file riêng tư của người khác) làm avatar")
  void updateAccount_foreignBlobKey_rejected() {
    UserAccount account = accountWithAvatar(OLD_AVATAR);
    UpdateAccountRequest request =
        new UpdateAccountRequest(
            "Nguyen Van A",
            null,
            "lab-document/2026/11/00000000-0000-0000-0000-000000000003.pdf",
            null,
            null,
            null);

    assertThatThrownBy(() -> service.updateAccount(1L, request, selfAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    assertThat(account.getAvatarBlobKey()).isEqualTo(OLD_AVATAR);
  }

  @Test
  @DisplayName("UH-39 storage lỗi: vẫn trả thông tin tài khoản, avatarUrl null")
  void getCurrentAccount_storageDown_returnsNullAvatarUrl() {
    accountWithAvatar(OLD_AVATAR);
    when(storageClient.signedUrl(OLD_AVATAR))
        .thenThrow(new BusinessException(ErrorCode.STORAGE_UNAVAILABLE, "down"));

    UserAccountResponse response = service.getCurrentAccount(1L);

    assertThat(response.avatarUrl()).isNull();
    assertThat(response.avatarBlobKey()).isEqualTo(OLD_AVATAR);
  }

  @Test
  @DisplayName("ACC-09 trả về cài đặt thông báo đang lưu")
  void getCurrentAccount_returnsNotificationPreferences() {
    UserAccount account = activeAccount("password123");
    account.setInAppNotificationEnabled(false);
    account.setEmailNotificationEnabled(true);
    account.setPushNotificationEnabled(true);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    UserAccountResponse response = service.getCurrentAccount(1L);

    assertThat(response.inAppNotificationEnabled()).isFalse();
    assertThat(response.emailNotificationEnabled()).isTrue();
    assertThat(response.pushNotificationEnabled()).isTrue();
  }

  // --- updateAccount ---

  @Test
  void updateAccount_bySelf_updatesFieldsAndRecordsAudit() {
    UserAccount account = activeAccount("password123");
    account.setAvatarBlobKey("avatars/1/avatar.png");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));
    when(userAccountRepository.save(any(UserAccount.class))).thenAnswer(i -> i.getArgument(0));

    UpdateAccountRequest request =
        new UpdateAccountRequest(
            " Tran Van B ",
            "0912345678",
            "avatars/1/avatar.png",
            true,
            false,
            true);

    UserAccountResponse response = service.updateAccount(1L, request, selfAuth);

    assertThat(response.fullName()).isEqualTo("Tran Van B");
    assertThat(response.avatarBlobKey()).isEqualTo("avatars/1/avatar.png");
    assertThat(account.getFullName()).isEqualTo("Tran Van B");
    assertThat(account.getPhoneNumber()).isEqualTo("0912345678");
    assertThat(account.getAvatarBlobKey()).isEqualTo("avatars/1/avatar.png");
    assertThat(account.isInAppNotificationEnabled()).isTrue();
    assertThat(account.isEmailNotificationEnabled()).isFalse();
    assertThat(account.isPushNotificationEnabled()).isTrue();
    assertThat(response.inAppNotificationEnabled()).isTrue();
    assertThat(response.emailNotificationEnabled()).isFalse();
    assertThat(response.pushNotificationEnabled()).isTrue();

    verify(userAccountRepository).save(account);
    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.ACCOUNT_PROFILE_UPDATED
                        && entry.targetType() == AuditTargetType.USER_ACCOUNT
                        && entry.targetId().equals(1L)));
  }

  @Test
  void updateAccount_byAdmin_success() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));
    when(userAccountRepository.save(any(UserAccount.class))).thenAnswer(i -> i.getArgument(0));

    UpdateAccountRequest request =
        new UpdateAccountRequest("Admin Edited", null, null, null, null, null);

    UserAccountResponse response = service.updateAccount(1L, request, adminAuth);

    assertThat(response.fullName()).isEqualTo("Admin Edited");
    // Other fields unchanged
    assertThat(account.getFullName()).isEqualTo("Admin Edited");
    verify(userAccountRepository).save(account);
    verify(auditLogService).recordSuccess(any());
  }

  @Test
  void updateAccount_byOtherNonAdmin_throwsAccessDenied() {
    UpdateAccountRequest request =
        new UpdateAccountRequest("Hacker", null, null, null, null, null);

    assertThatThrownBy(() -> service.updateAccount(1L, request, otherAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    verify(userAccountRepository, never()).save(any());
  }

  @Test
  void updateAccount_accountInactiveOrDeleted_throwsBusinessRuleViolation() {
    UserAccount inactiveAccount = activeAccount("password123");
    inactiveAccount.setStatus(UserAccountStatus.INACTIVE);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(inactiveAccount));

    UpdateAccountRequest request =
        new UpdateAccountRequest("New Name", null, null, null, null, null);

    assertThatThrownBy(() -> service.updateAccount(1L, request, adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
    verify(userAccountRepository, never()).save(any());
  }

  @Test
  void updateAccount_notFound_throwsResourceNotFound() {
    when(userAccountRepository.findById(1L)).thenReturn(Optional.empty());

    UpdateAccountRequest request =
        new UpdateAccountRequest("New Name", null, null, null, null, null);

    assertThatThrownBy(() -> service.updateAccount(1L, request, adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    verify(userAccountRepository, never()).save(any());
  }

  // --- deactivateAccount ---

  @Test
  void deactivateAccount_byAdmin_setsInactiveRevokesTokensAndRecordsAudit() {
    UserAccount account = activeAccount("password123");
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    service.deactivateAccount(1L, adminAuth);

    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.INACTIVE);
    assertThat(account.getDeletedAt()).isNotNull();
    verify(userAccountRepository).save(account);
    verify(authenticationService).revokeAllTokens(1L);
    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.ACCOUNT_DEACTIVATED
                        && entry.targetType() == AuditTargetType.USER_ACCOUNT
                        && entry.targetId().equals(1L)));
  }

  @Test
  void deactivateAccount_alreadyInactive_isIdempotent() {
    UserAccount account = activeAccount("password123");
    account.setStatus(UserAccountStatus.INACTIVE);
    Instant priorDeletedAt = Instant.now().minusSeconds(100);
    account.setDeletedAt(priorDeletedAt);
    when(userAccountRepository.findById(1L)).thenReturn(Optional.of(account));

    service.deactivateAccount(1L, adminAuth);

    assertThat(account.getStatus()).isEqualTo(UserAccountStatus.INACTIVE);
    assertThat(account.getDeletedAt()).isEqualTo(priorDeletedAt); // Không overwrite
    verify(userAccountRepository, never()).save(account);
    verify(authenticationService).revokeAllTokens(1L); // Vẫn gọi thu hồi tokens
    verify(auditLogService).recordSuccess(any());
  }

  @Test
  void deactivateAccount_byNonAdmin_throwsAccessDenied() {
    assertThatThrownBy(() -> service.deactivateAccount(1L, selfAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    verify(userAccountRepository, never()).findById(any());
    verify(authenticationService, never()).revokeAllTokens(any());
  }

  @Test
  void deactivateAccount_notFound_throwsResourceNotFound() {
    when(userAccountRepository.findById(1L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.deactivateAccount(1L, adminAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    verify(authenticationService, never()).revokeAllTokens(any());
  }
}

