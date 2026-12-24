package com.fa26se088.filmlink.service.account.impl;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.config.OtpProperties;
import com.fa26se088.filmlink.dto.account.request.ChangePasswordRequest;
import com.fa26se088.filmlink.dto.account.request.CreateAdminRequest;
import com.fa26se088.filmlink.dto.account.request.ForgotPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.RegisterRequest;
import com.fa26se088.filmlink.dto.account.request.ResendOtpRequest;
import com.fa26se088.filmlink.dto.account.request.ResetPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.UpdateAccountRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyEmailRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyPasswordResetOtpRequest;
import com.fa26se088.filmlink.dto.account.response.AccountBriefResponse;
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
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.account.event.UserAccountPasswordChangedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.utils.EmailUtils;
import com.fa26se088.filmlink.utils.ImageMetadataUtils;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserAccountServiceImpl implements UserAccountService {

  /** UC06: OTP hiệu lực 5 phút. */
  static final Duration OTP_TTL = Duration.ofMinutes(5);

  /** UC06 / UH-36: khoảng cách tối thiểu giữa 2 lần gửi OTP liên tiếp (60 giây). */
  static final int OTP_RESEND_COOLDOWN_SECONDS = 60;

  /** UC06 / UH-36: tối đa 3 lần tạo mã OTP trong cửa sổ 15 phút. */
  static final int OTP_MAX_PER_WINDOW = 3;

  /** UC06 / UH-36: độ dài cửa sổ giới hạn gửi lại OTP (15 phút). */
  static final Duration OTP_RESEND_WINDOW = Duration.ofMinutes(15);

  /**
   * UC06 / FND-03: tài khoản PENDING_VERIFICATION chưa xác thực email sau 24 giờ sẽ bị xoá bởi
   * job {@code AccountPurgeUnverifiedJob}.
   */
  static final Duration UNVERIFIED_PURGE_AFTER = Duration.ofHours(24);

  private static final int OTP_BOUND = 1_000_000;
  private static final int RESET_TOKEN_BYTES = 32;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final UserAccountRepository userAccountRepository;
  private final OtpCodeRepository otpCodeRepository;
  private final PasswordResetTokenRepository passwordResetTokenRepository;
  private final PasswordEncoder passwordEncoder;
  private final EmailClient emailClient;
  private final AuthenticationService authenticationService;
  private final UserAccountMapper userAccountMapper;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final StorageClient storageClient;
  private final OtpProperties otpProperties;
  private final Clock clock;

  /**
   * BR-01: tài khoản tự đăng ký luôn có role PHOTOGRAPHER, không nhận role từ request.
   *
   * <p>UC06: email đã tồn tại trả lỗi chung chung để không lộ danh sách người dùng. Hai request
   * đăng ký cùng email chạy song song bị chặn bởi unique {@code uq_user_accounts_email}, cũng trả
   * cùng lỗi đó.
   */
  @Override
  @Transactional
  public UserAccountResponse register(RegisterRequest request) {
    String email = EmailUtils.normalize(request.email());
    String fullName = request.fullName().strip();
    if (fullName.length() < 2) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Họ tên phải có 2–100 ký tự.");
    }
    if (userAccountRepository.existsByEmail(email)) {
      throw registrationRejected();
    }

    Instant now = clock.instant();
    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash(passwordEncoder.encode(request.password()));
    account.setFullName(fullName);
    account.setPhoneNumber(blankToNull(request.phoneNumber()));
    account.setRole(UserAccountRole.PHOTOGRAPHER);
    account.setStatus(UserAccountStatus.PENDING_VERIFICATION);
    account.setTermsAcceptedAt(now);
    try {
      userAccountRepository.saveAndFlush(account);
    } catch (DataIntegrityViolationException ex) {
      throw registrationRejected();
    }

    sendEmailVerificationOtp(account, now);
    return toResponse(account);
  }

  /**
   * UC06 bước 3: OTP 6 số, hiệu lực 5 phút, sai tối đa 5 lần. Sai, hết hạn hoặc đã sai đủ 5 lần
   * đều trả MSG11.
   *
   * <p>{@code noRollbackFor}: khi OTP sai, số lần sai phải được lưu dù method ném lỗi; nếu
   * rollback thì người dùng thử được vô hạn lần.
   */
  @Override
  @Transactional(noRollbackFor = BusinessException.class)
  public TokenResponse verifyEmail(VerifyEmailRequest request) {
    Instant now = clock.instant();
    UserAccount account =
        userAccountRepository
            .findByEmail(EmailUtils.normalize(request.email()))
            .filter(found -> found.getStatus() == UserAccountStatus.PENDING_VERIFICATION)
            .orElseThrow(UserAccountServiceImpl::otpInvalid);
    OtpCode otpCode =
        otpCodeRepository
            .findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
                account.getId(), OtpPurpose.EMAIL_VERIFICATION)
            .filter(code -> code.isUsableAt(now, otpProperties.maxFailedAttempts()))
            .orElseThrow(UserAccountServiceImpl::otpInvalid);

    if (!passwordEncoder.matches(request.otp(), otpCode.getCodeHash())) {
      otpCode.setFailedAttempts((short) (otpCode.getFailedAttempts() + 1));
      throw otpInvalid();
    }

    otpCode.setConsumedAt(now);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(now);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_OTP_VERIFIED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Xác thực OTP email thành công",
            null,
            Map.of("purpose", OtpPurpose.EMAIL_VERIFICATION.name())));
    return authenticationService.issueTokens(account.getId());
  }

  /**
   * UC06 / UH-36 / AUD-06: gửi lại mã OTP qua email theo đúng {@code purpose}.
   */
  @Override
  @Transactional
  public void resendOtp(ResendOtpRequest request) {
    Instant now = clock.instant();
    String email = EmailUtils.normalize(request.email());
    OtpPurpose purpose =
        request.purpose() != null ? request.purpose() : OtpPurpose.EMAIL_VERIFICATION;

    if (purpose == OtpPurpose.PASSWORD_RESET) {
      Optional<UserAccount> accountOpt = userAccountRepository.findByEmailForUpdate(email);
      if (accountOpt.isEmpty() || accountOpt.get().getStatus() != UserAccountStatus.ACTIVE) {
        return;
      }
      UserAccount account = accountOpt.get();
      enforceOtpRateLimit(account.getId(), OtpPurpose.PASSWORD_RESET, now);
      otpCodeRepository.invalidateAllUnconsumed(account.getId(), OtpPurpose.PASSWORD_RESET, now);
      sendPasswordResetOtp(account, now);
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.ACCOUNT_OTP_RESENT,
              AuditTargetType.USER_ACCOUNT,
              account.getId(),
              "Gửi lại mã OTP đặt lại mật khẩu",
              null,
              Map.of("purpose", OtpPurpose.PASSWORD_RESET.name())));
      return;
    }

    UserAccount account =
        userAccountRepository
            .findByEmailForUpdate(email)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với email này."));

    if (account.getStatus() != UserAccountStatus.PENDING_VERIFICATION) {
      throw new BusinessException(
          ErrorCode.BUSINESS_RULE_VIOLATION, "Tài khoản không ở trạng thái chờ xác thực email.");
    }

    enforceOtpRateLimit(account.getId(), OtpPurpose.EMAIL_VERIFICATION, now);
    otpCodeRepository.invalidateAllUnconsumed(account.getId(), OtpPurpose.EMAIL_VERIFICATION, now);
    sendEmailVerificationOtp(account, now);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_OTP_RESENT,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Gửi lại mã OTP xác thực email",
            null,
            Map.of("purpose", OtpPurpose.EMAIL_VERIFICATION.name())));
  }

  @Override
  @Transactional(readOnly = true)
  public UserAccountResponse getCurrentAccount(Long accountId) {
    return userAccountRepository
        .findById(accountId)
        .map(this::toResponse)
        .orElseThrow(
            () ->
                new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản."));
  }

  /**
   * UC04: Lấy cấu hình nhận thông báo của tài khoản để {@code NotificationService} kiểm tra
   * cờ {@code is_email_notification_enabled} và lấy email theo quy tắc R4.
   */
  @Override
  @Transactional(readOnly = true)
  public Optional<AccountNotificationPreferenceResponse> getNotificationPreference(Long accountId) {
    if (accountId == null) {
      return Optional.empty();
    }
    return userAccountRepository
        .findById(accountId)
        .map(
            account ->
                new AccountNotificationPreferenceResponse(
                    account.getId(),
                    account.getEmail(),
                    account.getFullName(),
                    account.isEmailNotificationEnabled(),
                    account.isInAppNotificationEnabled(),
                    account.isPushNotificationEnabled(),
                    account.getStatus() == UserAccountStatus.ACTIVE));
  }

  /**
   * UC02: đổi mật khẩu tài khoản.
   *
   * <ul>
   *   <li>Kiểm tra tài khoản tồn tại và đang ACTIVE.
   *   <li>Kiểm tra mật khẩu cũ khớp với hash hiện tại: sai thì ghi audit FAILURE và ném {@code
   *       ACCOUNT_OLD_PASSWORD_INVALID}.
   *   <li>Kiểm tra mật khẩu mới khác mật khẩu cũ: trùng thì ném {@code
   *       ACCOUNT_NEW_PASSWORD_SAME_AS_OLD}.
   *   <li>Lưu mật khẩu mới băm bằng BCrypt.
   *   <li>Thu hồi mọi refresh token qua {@link AuthenticationService#revokeAllTokens(Long)} để
   *       đăng xuất mọi phiên khác (dùng index {@code ix_refresh_tokens_active_by_account}).
   *   <li>Phát sự kiện {@link UserAccountPasswordChangedEvent} để domain notification gửi email cảnh
   *       báo bảo mật sau khi commit transaction (không gọi {@link EmailClient} trực tiếp).
   *   <li>Ghi audit log SUCCESS (không chứa thông tin mật khẩu).
   * </ul>
   */
  @Override
  @Transactional
  public void changePassword(Long accountId, ChangePasswordRequest request) {
    UserAccount account =
        userAccountRepository
            .findById(accountId)
            .filter(found -> found.getStatus() == UserAccountStatus.ACTIVE)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản."));

    if (!passwordEncoder.matches(request.oldPassword(), account.getPasswordHash())) {
      auditLogService.recordFailure(
          new AuditEntry(
              AuditAction.ACCOUNT_PASSWORD_CHANGED,
              AuditTargetType.USER_ACCOUNT,
              accountId,
              "Mật khẩu cũ không chính xác",
              null,
              null));
      throw new BusinessException(
          ErrorCode.ACCOUNT_OLD_PASSWORD_INVALID, "Mật khẩu cũ không chính xác.");
    }

    if (request.oldPassword().equals(request.newPassword())
        || passwordEncoder.matches(request.newPassword(), account.getPasswordHash())) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_NEW_PASSWORD_SAME_AS_OLD, "Mật khẩu mới phải khác mật khẩu hiện tại.");
    }

    account.setPasswordHash(passwordEncoder.encode(request.newPassword()));
    account.setMustChangePassword(false);
    account.incrementTokenVersion();
    userAccountRepository.saveAndFlush(account);

    authenticationService.revokeAllTokens(accountId);

    // Phát sự kiện để domain notification gửi email cảnh báo bảo mật sau khi transaction commit (AFTER_COMMIT)
    eventPublisher.publishEvent(
        new UserAccountPasswordChangedEvent(
            account.getId(), account.getEmail(), account.getFullName()));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_PASSWORD_CHANGED,
            AuditTargetType.USER_ACCOUNT,
            accountId,
            "Người dùng tự đổi mật khẩu",
            null,
            null));
  }

  /**
   * SCR-03 bước 1: yêu cầu gửi mã OTP đặt lại mật khẩu qua email.
   *
   * <ul>
   *   <li>Chuẩn hoá email (trim + chữ thường).
   *   <li>Tìm tài khoản: nếu không tồn tại hoặc không ACTIVE, kết thúc thành công bình thường (không
   *       ném exception) để tránh lộ email (enumeration attack).
   *   <li>Kiểm tra quy tắc 60 giây (UH-36): khoảng cách với lần tạo mã gần nhất phải ≥ 60 giây.
   *   <li>Kiểm tra quy tắc 15 phút (UH-36): trong 15 phút gần nhất không quá 3 lần tạo mã.
   *   <li>Vô hiệu hoá toàn bộ mã OTP mục đích PASSWORD_RESET cũ chưa sử dụng.
   *   <li>Sinh mã OTP 6 số mới, băm BCrypt, lưu DB và gửi qua EmailClient (ngoại lệ trừ OTP).
   * </ul>
   */
  @Override
  @Transactional
  public void forgotPassword(ForgotPasswordRequest request) {
    Instant now = clock.instant();
    String email = EmailUtils.normalize(request.email());

    Optional<UserAccount> accountOpt = userAccountRepository.findByEmailForUpdate(email);
    if (accountOpt.isEmpty()) {
      log.info("[ForgotPassword] Yêu cầu đặt lại mật khẩu cho email không tồn tại.");
      return;
    }

    UserAccount account = accountOpt.get();
    if (account.getStatus() == UserAccountStatus.PENDING_VERIFICATION) {
      emailClient.send(
          account.getEmail(),
          "FilmLink - Tài khoản chưa xác thực email",
          "Tài khoản FilmLink của bạn chưa hoàn tất xác thực email nên chưa thể đặt lại mật khẩu. "
              + "Vui lòng sử dụng chức năng gửi lại mã OTP xác thực email để kích hoạt tài khoản.");
      return;
    }
    if (account.getStatus() != UserAccountStatus.ACTIVE) {
      log.info("[ForgotPassword] Yêu cầu đặt lại mật khẩu cho tài khoản không ACTIVE.");
      return;
    }

    enforceOtpRateLimit(account.getId(), OtpPurpose.PASSWORD_RESET, now);
    otpCodeRepository.invalidateAllUnconsumed(account.getId(), OtpPurpose.PASSWORD_RESET, now);
    sendPasswordResetOtp(account, now);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_PASSWORD_RESET_REQUESTED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Yêu cầu gửi mã OTP đặt lại mật khẩu",
            null,
            null));
  }

  /**
   * SCR-03 bước 2 (AUD-01): xác thực mã OTP đặt lại mật khẩu và cấp token ngẫu nhiên dùng một lần
   * (lưu SHA-256 hex trong {@code password_reset_tokens}).
   */
  @Override
  @Transactional(noRollbackFor = BusinessException.class)
  public PasswordResetTokenResponse verifyPasswordResetOtp(VerifyPasswordResetOtpRequest request) {
    Instant now = clock.instant();
    String email = EmailUtils.normalize(request.email());

    UserAccount account =
        userAccountRepository
            .findByEmail(email)
            .filter(found -> found.getStatus() == UserAccountStatus.ACTIVE)
            .orElseThrow(UserAccountServiceImpl::otpInvalid);

    OtpCode otpCode =
        otpCodeRepository
            .findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(
                account.getId(), OtpPurpose.PASSWORD_RESET)
            .filter(code -> code.isUsableAt(now, otpProperties.maxFailedAttempts()))
            .orElseThrow(UserAccountServiceImpl::otpInvalid);

    if (!passwordEncoder.matches(request.otp(), otpCode.getCodeHash())) {
      otpCode.setFailedAttempts((short) (otpCode.getFailedAttempts() + 1));
      throw otpInvalid();
    }

    otpCode.setConsumedAt(now);
    passwordResetTokenRepository.invalidateAllActiveByAccountId(account.getId(), now);

    byte[] randomBytes = new byte[RESET_TOKEN_BYTES];
    SECURE_RANDOM.nextBytes(randomBytes);
    String rawResetToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

    PasswordResetToken resetToken = new PasswordResetToken();
    resetToken.setUserAccount(account);
    resetToken.setTokenHash(sha256Hex(rawResetToken));
    resetToken.setCreatedAt(now);
    resetToken.setExpiresAt(now.plus(otpProperties.resetTokenTtl()));
    passwordResetTokenRepository.save(resetToken);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_OTP_VERIFIED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Xác thực OTP đặt lại mật khẩu thành công",
            null,
            Map.of("purpose", OtpPurpose.PASSWORD_RESET.name())));

    return new PasswordResetTokenResponse(rawResetToken);
  }

  /**
   * SCR-03 bước 3 (AUD-01): đặt mật khẩu mới bằng token dùng một lần. Thu hồi toàn bộ refresh
   * token, tăng {@code token_version} để vô hiệu hoá access JWT cũ ngay lập tức, và vô hiệu hoá
   * toàn bộ OTP/reset token còn lại.
   */
  @Override
  @Transactional
  public void resetPassword(ResetPasswordRequest request) {
    Instant now = clock.instant();
    String tokenHash = sha256Hex(request.resetToken());
    PasswordResetToken resetToken =
        passwordResetTokenRepository
            .findByTokenHashForUpdate(tokenHash)
            .filter(token -> token.isUsableAt(now))
            .orElseThrow(UserAccountServiceImpl::otpInvalid);

    UserAccount account = resetToken.getUserAccount();
    if (account == null || account.getStatus() != UserAccountStatus.ACTIVE) {
      throw otpInvalid();
    }

    if (passwordEncoder.matches(request.newPassword(), account.getPasswordHash())) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_NEW_PASSWORD_SAME_AS_OLD, "Mật khẩu mới phải khác mật khẩu hiện tại.");
    }

    resetToken.setConsumedAt(now);
    account.setPasswordHash(passwordEncoder.encode(request.newPassword()));
    account.setMustChangePassword(false);
    account.setFailedLoginCount((short) 0);
    account.setLoginLockedUntil(null);
    account.incrementTokenVersion();
    userAccountRepository.saveAndFlush(account);

    authenticationService.revokeAllTokens(account.getId());
    otpCodeRepository.invalidateAllUnconsumedByAccountId(account.getId(), now);
    passwordResetTokenRepository.invalidateAllActiveByAccountId(account.getId(), now);

    eventPublisher.publishEvent(
        new UserAccountPasswordChangedEvent(
            account.getId(), account.getEmail(), account.getFullName()));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_PASSWORD_RESET,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Người dùng đặt lại mật khẩu thành công qua luồng quên mật khẩu (SCR-03)",
            null,
            null));
  }

  /**
   * UC06 / FND-03: xoá hàng loạt tài khoản {@code PENDING_VERIFICATION} được tạo từ hơn 24 giờ
   * trước. Idempotent — chạy lại khi không còn bản ghi phù hợp thì xoá 0 dòng, không lỗi.
   *
   * <ul>
   *   <li>Đếm trước để log rõ ràng số bản ghi sẽ bị xoá.
   *   <li>Xoá bằng JPQL bulk-delete (1 câu DELETE duy nhất, tận dụng index {@code
   *       ix_user_accounts_unverified_created}).
   *   <li>Ghi audit SUCCESS — actor là System vì Scheduler không có SecurityContext.
   * </ul>
   */
  @Override
  @Transactional
  public void purgeUnverifiedAccounts() {
    Instant deadline = Instant.now().minus(UNVERIFIED_PURGE_AFTER);

    // Đếm trước để ghi log số bản ghi sẽ bị xoá; idempotent nếu job chạy lại sau khi xoá xong
    long toDelete =
        userAccountRepository.countByStatusAndCreatedAtBefore(
            UserAccountStatus.PENDING_VERIFICATION, deadline);

    log.info(
        "[AccountPurgeUnverifiedJob] Tìm thấy {} tài khoản PENDING_VERIFICATION tạo trước {} cần xoá.",
        toDelete,
        deadline);

    if (toDelete == 0) {
      log.info("[AccountPurgeUnverifiedJob] Không có bản ghi nào cần xoá. Job kết thúc.");
      return;
    }

    int deleted =
        userAccountRepository.deleteByStatusAndCreatedAtBefore(
            UserAccountStatus.PENDING_VERIFICATION, deadline);

    log.info("[AccountPurgeUnverifiedJob] Đã xoá {} tài khoản chưa xác thực.", deleted);

    // Ghi audit actor System (SecurityContext trống trong Scheduler — auditLogService tự ghi System)
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_UNVERIFIED_PURGED,
            AuditTargetType.USER_ACCOUNT,
            null,
            "Job xoá " + deleted + " tài khoản PENDING_VERIFICATION tạo trước " + deadline,
            null,
            null));
  }

  @Override
  @Transactional
  public UserAccountResponse createAdmin(CreateAdminRequest request) {
    String email = EmailUtils.normalize(request.email());
    String fullName = request.fullName().strip();
    if (fullName.length() < 2) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Họ tên phải có 2–100 ký tự.");
    }
    if (userAccountRepository.existsByEmail(email)) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS, "Email đã được sử dụng trong hệ thống.");
    }

    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash(passwordEncoder.encode(request.password()));
    account.setFullName(fullName);
    account.setPhoneNumber(blankToNull(request.phoneNumber()));
    account.setRole(UserAccountRole.ADMIN);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(Instant.now());
    account.setTermsAcceptedAt(Instant.now());

    try {
      userAccountRepository.saveAndFlush(account);
    } catch (DataIntegrityViolationException ex) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS, "Email đã được sử dụng trong hệ thống.");
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_ADMIN_CREATED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Admin tạo tài khoản Admin mới: " + email,
            null,
            Map.of("email", account.getEmail(), "role", account.getRole().name())));

    return toResponse(account);
  }

  @Override
  @Transactional
  public int cleanupExpiredOtpsAndResetTokens() {
    Instant now = clock.instant();
    Instant cutoff = now.minus(otpProperties.retention());
    int deletedOtps = otpCodeRepository.deleteOldInactive(cutoff, now);
    int deletedResetTokens = passwordResetTokenRepository.deleteOldInactive(cutoff, now);
    int total = deletedOtps + deletedResetTokens;
    if (total > 0) {
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.ACCOUNT_OTP_PURGED,
              AuditTargetType.USER_ACCOUNT,
              null,
              "Dọn dẹp " + deletedOtps + " OTP và " + deletedResetTokens + " reset token cũ",
              null,
              Map.of("deletedOtps", deletedOtps, "deletedResetTokens", deletedResetTokens)));
    }
    return total;
  }

  /** UC06 bước 2: sinh OTP bằng {@link SecureRandom}, chỉ lưu BCrypt hash, gửi mã gốc qua email. */
  private void sendEmailVerificationOtp(UserAccount account, Instant now) {
    String code = String.format("%06d", SECURE_RANDOM.nextInt(OTP_BOUND));
    OtpCode otpCode = new OtpCode();
    otpCode.setUserAccount(account);
    otpCode.setPurpose(OtpPurpose.EMAIL_VERIFICATION);
    otpCode.setCodeHash(passwordEncoder.encode(code));
    otpCode.setExpiresAt(now.plus(otpProperties.ttl()));
    otpCodeRepository.save(otpCode);

    emailClient.send(
        account.getEmail(),
        "FilmLink - Mã xác thực email",
        "Mã xác thực của bạn là "
            + code
            + ". Mã có hiệu lực trong "
            + otpProperties.ttlMinutes()
            + " phút. Không chia sẻ mã này cho bất kỳ ai.");
  }

  private void sendPasswordResetOtp(UserAccount account, Instant now) {
    String code = String.format("%06d", SECURE_RANDOM.nextInt(OTP_BOUND));
    OtpCode otpCode = new OtpCode();
    otpCode.setUserAccount(account);
    otpCode.setPurpose(OtpPurpose.PASSWORD_RESET);
    otpCode.setCodeHash(passwordEncoder.encode(code));
    otpCode.setExpiresAt(now.plus(otpProperties.ttl()));
    otpCodeRepository.save(otpCode);

    emailClient.send(
        account.getEmail(),
        "FilmLink - Đặt lại mật khẩu",
        "Mã xác nhận đặt lại mật khẩu của bạn là "
            + code
            + ". Mã có hiệu lực trong "
            + otpProperties.ttlMinutes()
            + " phút. Nếu bạn không yêu cầu đặt lại mật khẩu, vui lòng bỏ qua email này.");
  }

  private void enforceOtpRateLimit(Long accountId, OtpPurpose purpose, Instant now) {
    Optional<OtpCode> latestOtp =
        otpCodeRepository.findFirstByUserAccountIdAndPurposeOrderByCreatedAtDesc(accountId, purpose);
    if (latestOtp.isPresent() && latestOtp.get().getCreatedAt() != null) {
      long secondsSinceLast = Duration.between(latestOtp.get().getCreatedAt(), now).getSeconds();
      int cooldown = otpProperties.resendCooldownSeconds();
      if (secondsSinceLast < cooldown) {
        long retryAfter = Math.max(1L, cooldown - secondsSinceLast);
        throw new BusinessException(
            ErrorCode.ACCOUNT_OTP_RESEND_TOO_FAST,
            "Vui lòng đợi ít nhất " + retryAfter + " giây trước khi yêu cầu gửi lại mã OTP.",
            Map.of("retryAfterSeconds", retryAfter));
      }
    }

    Instant windowStart = now.minus(otpProperties.window());
    long countInWindow =
        otpCodeRepository.countByUserAccountIdAndPurposeAndCreatedAtAfter(
            accountId, purpose, windowStart);
    if (countInWindow >= otpProperties.maxResendsPerWindow()) {
      long retryAfter = otpProperties.window().toSeconds();
      throw new BusinessException(
          ErrorCode.ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED,
          "Bạn đã vượt quá số lần yêu cầu gửi mã OTP (tối đa "
              + otpProperties.maxResendsPerWindow()
              + " lần trong "
              + otpProperties.windowMinutes()
              + " phút). Vui lòng thử lại sau.",
          Map.of("retryAfterSeconds", retryAfter));
    }
  }

  private static String sha256Hex(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("JVM thiếu SHA-256", ex);
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  private static BusinessException registrationRejected() {
    return new BusinessException(
        ErrorCode.ACCOUNT_REGISTRATION_REJECTED, "Không thể đăng ký bằng email này.");
  }

  private static BusinessException otpInvalid() {
    return new BusinessException(
        ErrorCode.ACCOUNT_OTP_INVALID, "Mã xác thực không đúng hoặc đã hết hạn.");
  }

  @Override
  @Transactional(readOnly = true)
  public UserAccountResponse getAccountById(Long id, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để truy cập tài nguyên này.");
    }

    if (currentAccount.role() != UserAccountRole.ADMIN && !currentAccount.id().equals(id)) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Bạn không có quyền truy cập thông tin tài khoản này.");
    }

    UserAccount account =
        userAccountRepository
            .findById(id)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với id: " + id));

    return toResponse(account);
  }

  @Override
  @Transactional(readOnly = true)
  public UserAccountResponse getAccountByEmail(String email, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để truy cập tài nguyên này.");
    }

    String normalizedEmail = EmailUtils.normalize(email);
    if (normalizedEmail == null || normalizedEmail.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Email không được để trống.");
    }

    if (currentAccount.role() != UserAccountRole.ADMIN
        && !currentAccount.email().equalsIgnoreCase(normalizedEmail)) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Bạn không có quyền truy cập thông tin tài khoản này.");
    }

    UserAccount account =
        userAccountRepository
            .findByEmail(normalizedEmail)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với email: " + email));

    return toResponse(account);
  }

  @Override
  @Transactional
  public UserAccountResponse updateAccount(
      Long id, UpdateAccountRequest request, AuthenticatedAccount currentAccount) {
    if (currentAccount == null) {
      throw new BusinessException(
          ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để truy cập tài nguyên này.");
    }

    if (currentAccount.role() != UserAccountRole.ADMIN && !currentAccount.id().equals(id)) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Bạn không có quyền chỉnh sửa tài khoản này.");
    }

    UserAccount account =
        userAccountRepository
            .findById(id)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với id: " + id));

    requireEditable(account);

    account.setFullName(request.fullName().strip());
    if (request.phoneNumber() != null) {
      account.setPhoneNumber(blankToNull(request.phoneNumber()));
    }
    if (request.avatarBlobKey() != null) {
      applyAvatarBlobKey(account, blankToNull(request.avatarBlobKey()));
    }
    if (request.inAppNotificationEnabled() != null) {
      account.setInAppNotificationEnabled(request.inAppNotificationEnabled());
    }
    if (request.emailNotificationEnabled() != null) {
      account.setEmailNotificationEnabled(request.emailNotificationEnabled());
    }
    if (request.pushNotificationEnabled() != null) {
      account.setPushNotificationEnabled(request.pushNotificationEnabled());
    }

    UserAccount saved = userAccountRepository.save(account);
    recordProfileUpdated(saved, "Cập nhật thông tin tài khoản: ");
    return toResponse(saved);
  }

  /**
   * ACC-09, SCR-05: JPG/PNG tối đa 5 MB ({@link StoragePurpose#AVATAR} kiểm). Commit xong mới xoá
   * ảnh cũ; rollback thì xoá ảnh vừa tải lên, nên DB không bao giờ trỏ tới file đã mất.
   */
  @Override
  @Transactional
  public UserAccountResponse updateAvatar(Long accountId, MultipartFile file) {
    UserAccount account = requireAccount(accountId);
    requireEditable(account);

    String oldBlobKey = account.getAvatarBlobKey();
    String newBlobKey = uploadAvatar(file);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            deleteAvatarBlobQuietly(status == STATUS_COMMITTED ? oldBlobKey : newBlobKey);
          }
        });
    account.setAvatarBlobKey(newBlobKey);
    UserAccount saved = userAccountRepository.saveAndFlush(account);
    recordProfileUpdated(saved, "Cập nhật ảnh đại diện: ");
    return toResponse(saved);
  }

  @Override
  @Transactional
  public void deleteAvatar(Long accountId) {
    UserAccount account = requireAccount(accountId);
    requireEditable(account);
    if (account.getAvatarBlobKey() == null) {
      return;
    }
    applyAvatarBlobKey(account, null);
    recordProfileUpdated(userAccountRepository.save(account), "Gỡ ảnh đại diện: ");
  }

  /**
   * N-08, BE2-09: tải lên hoặc thay ảnh bìa hồ sơ (JPEG/PNG <= 10 MB), xoá EXIF/GPS và xoay đúng
   * hướng qua {@link ImageMetadataUtils#strip(byte[], long)}. Xoá ảnh cũ sau khi commit; nếu
   * rollback thì xoá ảnh mới tải lên.
   */
  @Override
  @Transactional
  public UserAccountResponse updateCover(Long accountId, MultipartFile file) {
    UserAccount account = requireAccount(accountId);
    requireEditable(account);

    String oldBlobKey = account.getCoverBlobKey();
    String newBlobKey = uploadCover(file);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCompletion(int status) {
            deleteCoverBlobQuietly(status == STATUS_COMMITTED ? oldBlobKey : newBlobKey);
          }
        });
    account.setCoverBlobKey(newBlobKey);
    UserAccount saved = userAccountRepository.saveAndFlush(account);
    recordProfileUpdated(saved, "Cập nhật ảnh bìa hồ sơ: ");
    return toResponse(saved);
  }

  @Override
  @Transactional
  public void deleteCover(Long accountId) {
    UserAccount account = requireAccount(accountId);
    requireEditable(account);
    String currentBlobKey = account.getCoverBlobKey();
    if (currentBlobKey == null) {
      return;
    }
    account.setCoverBlobKey(null);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            deleteCoverBlobQuietly(currentBlobKey);
          }
        });
    recordProfileUpdated(userAccountRepository.save(account), "Gỡ ảnh bìa hồ sơ: ");
  }

  /**
   * Client chỉ được giữ nguyên hoặc gỡ ảnh. Không nhận key khác: response trả link có chữ ký cho key
   * này, nên nhận key tuỳ ý sẽ cho phép xem file riêng tư của người khác (NFR-PRI-02).
   */
  private void applyAvatarBlobKey(UserAccount account, String requestedBlobKey) {
    String currentBlobKey = account.getAvatarBlobKey();
    if (Objects.equals(requestedBlobKey, currentBlobKey)) {
      return;
    }
    if (requestedBlobKey != null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Không thể đặt ảnh đại diện bằng blob key. Hãy tải ảnh lên qua API ảnh đại diện.");
    }
    account.setAvatarBlobKey(null);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            deleteAvatarBlobQuietly(currentBlobKey);
          }
        });
  }

  private String uploadAvatar(MultipartFile file) {
    try (InputStream content = file.getInputStream()) {
      return storageClient.upload(
          StoragePurpose.AVATAR, file.getOriginalFilename(), content, file.getSize());
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file tải lên. Vui lòng thử lại.");
    }
  }

  /** Xoá lỗi chỉ ghi log: file mồ côi chấp nhận được. */
  private void deleteAvatarBlobQuietly(String blobKey) {
    if (!StoragePurpose.AVATAR.matches(blobKey)) {
      return;
    }
    try {
      storageClient.delete(blobKey);
    } catch (RuntimeException ex) {
      log.warn("Could not delete avatar blob {}", blobKey, ex);
    }
  }

  private String uploadCover(MultipartFile file) {
    long maxBytes = StoragePurpose.COVER_IMAGE.maxSizeBytes();
    if (file == null || file.isEmpty() || file.getSize() <= 0) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TYPE_NOT_ALLOWED, "Vui lòng chọn ảnh bìa hợp lệ (JPEG hoặc PNG).");
    }
    if (file.getSize() > maxBytes) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TOO_LARGE, "Ảnh bìa không được vượt quá 10 MB.");
    }
    byte[] rawBytes;
    try {
      rawBytes = file.getBytes();
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_UNAVAILABLE, "Không đọc được file ảnh bìa tải lên. Vui lòng thử lại.");
    }
    if (rawBytes.length == 0) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TYPE_NOT_ALLOWED, "Ảnh bìa không được rỗng.");
    }
    if (rawBytes.length > maxBytes) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TOO_LARGE, "Ảnh bìa không được vượt quá 10 MB.");
    }
    byte[] stripped;
    try {
      stripped = ImageMetadataUtils.strip(rawBytes, maxBytes);
    } catch (IOException ex) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TYPE_NOT_ALLOWED,
          "Chỉ chấp nhận ảnh bìa định dạng JPEG hoặc PNG hợp lệ (tối đa 25 triệu điểm ảnh).");
    }
    if (stripped.length > maxBytes) {
      throw new BusinessException(
          ErrorCode.STORAGE_FILE_TOO_LARGE, "Ảnh bìa sau khi xử lý vượt quá giới hạn 10 MB.");
    }
    return storageClient.upload(
        StoragePurpose.COVER_IMAGE,
        file.getOriginalFilename(),
        new ByteArrayInputStream(stripped),
        stripped.length);
  }

  private void deleteCoverBlobQuietly(String blobKey) {
    if (!StoragePurpose.COVER_IMAGE.matches(blobKey)) {
      return;
    }
    try {
      storageClient.delete(blobKey);
    } catch (RuntimeException ex) {
      log.warn("Could not delete cover blob {}", blobKey, ex);
    }
  }

  private UserAccountResponse toResponse(UserAccount account) {
    return userAccountMapper.toResponse(account, avatarUrl(account), coverUrl(account));
  }

  private URI coverUrl(UserAccount account) {
    String blobKey = account.getCoverBlobKey();
    if (!StoragePurpose.COVER_IMAGE.matches(blobKey)) {
      return null;
    }
    try {
      return storageClient.signedUrl(blobKey);
    } catch (BusinessException ex) {
      log.warn("Could not sign cover URL of account {}", account.getId(), ex);
      return null;
    }
  }

  /** UH-39: storage lỗi thì chỉ thiếu ảnh, thông tin tài khoản vẫn trả về. */
  private URI avatarUrl(UserAccount account) {
    String blobKey = account.getAvatarBlobKey();
    if (!StoragePurpose.AVATAR.matches(blobKey)) {
      return null;
    }
    try {
      return storageClient.signedUrl(blobKey);
    } catch (BusinessException ex) {
      log.warn("Could not sign avatar URL of account {}", account.getId(), ex);
      return null;
    }
  }

  private UserAccount requireAccount(Long accountId) {
    return userAccountRepository
        .findById(accountId)
        .orElseThrow(
            () ->
                new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản."));
  }

  private static void requireEditable(UserAccount account) {
    if (account.getStatus() == UserAccountStatus.DELETED
        || account.getStatus() == UserAccountStatus.INACTIVE) {
      throw new BusinessException(
          ErrorCode.BUSINESS_RULE_VIOLATION,
          "Không thể chỉnh sửa tài khoản đã bị vô hiệu hoá hoặc xoá.");
    }
  }

  private void recordProfileUpdated(UserAccount account, String summaryPrefix) {
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_PROFILE_UPDATED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            summaryPrefix + account.getEmail(),
            null,
            null));
  }

  @Override
  @Transactional
  public void deactivateAccount(Long id, AuthenticatedAccount currentAccount) {
    if (currentAccount == null || currentAccount.role() != UserAccountRole.ADMIN) {
      throw new BusinessException(
          ErrorCode.ACCESS_DENIED, "Chỉ quản trị viên mới có quyền vô hiệu hoá tài khoản.");
    }

    UserAccount account =
        userAccountRepository
            .findById(id)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với id: " + id));

    Instant now = clock.instant();
    if (account.getStatus() != UserAccountStatus.INACTIVE) {
      account.setStatus(UserAccountStatus.INACTIVE);
      account.setDeletedAt(now);
      account.incrementTokenVersion();
      userAccountRepository.save(account);
    }

    // Đăng xuất, thu hồi mọi refresh token, OTP và reset token còn hiệu lực
    authenticationService.revokeAllTokens(id);
    otpCodeRepository.invalidateAllUnconsumedByAccountId(id, now);
    passwordResetTokenRepository.invalidateAllActiveByAccountId(id, now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_DEACTIVATED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Vô hiệu hoá tài khoản: " + account.getEmail(),
            null,
            null));
  }

  @Override
  @Transactional(readOnly = true)
  public Map<Long, AccountBriefResponse> getAccountBriefs(Collection<Long> accountIds) {
    if (accountIds == null || accountIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, AccountBriefResponse> result = new HashMap<>();
    for (UserAccount account : userAccountRepository.findAllById(accountIds)) {
      result.put(
          account.getId(),
          new AccountBriefResponse(
              account.getId(), account.getFullName(), account.getPhoneNumber()));
    }
    return result;
  }
}
