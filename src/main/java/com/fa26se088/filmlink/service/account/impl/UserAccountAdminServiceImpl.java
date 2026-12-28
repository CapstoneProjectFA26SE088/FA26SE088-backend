package com.fa26se088.filmlink.service.account.impl;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.account.request.CreateModeratorRequest;
import com.fa26se088.filmlink.dto.account.request.LockAccountRequest;
import com.fa26se088.filmlink.dto.account.response.AdminAccountDetailResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountLabSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.account.UserAccountMapper;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.account.UserAccountAdminService;
import com.fa26se088.filmlink.service.account.event.AccountLockedEvent;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.utils.EmailUtils;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Triển khai UC11: quản trị tài khoản người dùng của Admin. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserAccountAdminServiceImpl implements UserAccountAdminService {

  private static final int MIN_QUERY_LENGTH = 2;
  private static final int MAX_QUERY_LENGTH = 100;
  private static final int TEMP_PASSWORD_LENGTH = 12;
  private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
  private static final String DIGITS = "23456789";
  private static final String SPECIAL = "@#$%!&*";
  private static final String ALL_PASSWORD_CHARS = UPPER + LOWER + DIGITS + SPECIAL;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private final UserAccountRepository userAccountRepository;
  private final AdminAccountReader adminAccountReader;
  private final AuthenticationService authenticationService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final PasswordEncoder passwordEncoder;
  private final EmailClient emailClient;
  private final StorageClient storageClient;
  private final UserAccountMapper userAccountMapper;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminAccountSummaryResponse> listAccounts(
      String query, UserAccountRole role, UserAccountStatus status, Pageable pageable) {
    Pageable normalized = PageableUtils.unsorted(pageable);
    String escapedPattern = buildSearchPattern(query);
    Page<AdminAccountSummaryResponse> page =
        adminAccountReader.searchAccounts(escapedPattern, role, status, normalized);
    return PageResponse.from(page);
  }

  @Override
  @Transactional(readOnly = true)
  public AdminAccountDetailResponse getAccountDetail(Long accountId) {
    UserAccount account = requireAccount(accountId);
    return toDetailResponse(account);
  }

  /** BR-36, UC11: khoá tài khoản ACTIVE, thu hồi token và phát AccountLockedEvent. */
  @Override
  @Transactional
  public AdminAccountDetailResponse lockAccount(
      Long accountId, LockAccountRequest request, Long adminAccountId) {
    if (adminAccountId != null && adminAccountId.equals(accountId)) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_SELF_LOCK_NOT_ALLOWED,
          "Quản trị viên không thể tự khoá tài khoản của chính mình.");
    }

    UserAccount account = requireAccountForUpdate(accountId);
    if (account.getStatus() != UserAccountStatus.ACTIVE) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_STATUS_INVALID,
          "Chỉ có thể khoá tài khoản đang ở trạng thái ACTIVE.");
    }

    String trimmedReason = request.reason().trim();
    if (trimmedReason.length() < 10 || trimmedReason.length() > 500) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "reason",
          "Lý do khoá tài khoản phải từ 10 đến 500 ký tự.");
    }

    AdminAccountLabSummaryResponse lab =
        account.getRole() == UserAccountRole.FILM_LAB_OWNER
            ? adminAccountReader.findLabByOwner(accountId).orElse(null)
            : null;
    long openOrderCount =
        adminAccountReader.countOpenOrders(accountId, lab != null ? lab.id() : null);

    if (account.getRole() == UserAccountRole.FILM_LAB_OWNER
        && openOrderCount > 0
        && !Boolean.TRUE.equals(request.confirmOpenOrders())) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_LOCK_CONFIRMATION_REQUIRED,
          "Chủ Film Lab đang có "
              + openOrderCount
              + " đơn dịch vụ đang mở. Vui lòng xác nhận để tiếp tục khoá tài khoản.",
          Map.of("openOrderCount", openOrderCount));
    }

    Instant now = clock.instant();
    UserAccountStatus previousStatus = account.getStatus();
    account.setStatus(UserAccountStatus.LOCKED);
    account.setLockReason(trimmedReason);
    account.setLockedAt(now);
    account.setLockedBy(
        adminAccountId != null ? userAccountRepository.getReferenceById(adminAccountId) : null);
    account = userAccountRepository.saveAndFlush(account);

    authenticationService.revokeAllTokens(accountId);

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("status", UserAccountStatus.LOCKED.name());
    after.put("lockReason", trimmedReason);
    after.put("openOrderCount", openOrderCount);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_LOCKED,
            AuditTargetType.USER_ACCOUNT,
            accountId,
            "Admin khoá tài khoản " + account.getEmail(),
            Map.of("status", previousStatus.name()),
            after));

    eventPublisher.publishEvent(
        new NotificationEvent(
            accountId,
            NotificationType.SECURITY,
            "Tài khoản của bạn đã bị khoá",
            "Tài khoản FilmLink của bạn đã bị quản trị viên tạm khoá. Lý do: " + trimmedReason,
            null));

    eventPublisher.publishEvent(new AccountLockedEvent(accountId, adminAccountId));

    return toDetailResponse(account, lab, openOrderCount);
  }

  /** BR-36, UC11: mở khoá tài khoản LOCKED về ACTIVE và phát AccountUnlockedEvent. */
  @Override
  @Transactional
  public AdminAccountDetailResponse unlockAccount(Long accountId, Long adminAccountId) {
    UserAccount account = requireAccountForUpdate(accountId);
    if (account.getStatus() != UserAccountStatus.LOCKED) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_STATUS_INVALID,
          "Chỉ có thể mở khoá tài khoản đang ở trạng thái LOCKED.");
    }

    Map<String, Object> before = new LinkedHashMap<>();
    before.put("status", UserAccountStatus.LOCKED.name());
    if (account.getLockReason() != null) {
      before.put("lockReason", account.getLockReason());
    }

    account.setStatus(UserAccountStatus.ACTIVE);
    account.setLockReason(null);
    account.setLockedAt(null);
    account.setLockedBy(null);
    account = userAccountRepository.saveAndFlush(account);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_UNLOCKED,
            AuditTargetType.USER_ACCOUNT,
            accountId,
            "Admin mở khoá tài khoản " + account.getEmail(),
            before,
            Map.of("status", UserAccountStatus.ACTIVE.name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            accountId,
            NotificationType.SECURITY,
            "Tài khoản của bạn đã được mở khoá",
            "Quản trị viên đã mở khoá tài khoản FilmLink của bạn. Bạn có thể đăng nhập lại ngay bây giờ.",
            null));

    eventPublisher.publishEvent(new AccountUnlockedEvent(accountId, adminAccountId));

    return toDetailResponse(account);
  }

  /** BR-01, BR-05, UC11: tạo tài khoản Moderator mới với mật khẩu tạm và gửi email. */
  @Override
  @Transactional
  public UserAccountResponse createModerator(CreateModeratorRequest request) {
    String email = EmailUtils.normalize(request.email());
    String fullName = request.fullName().strip();
    if (fullName.length() < 2 || fullName.length() > 100) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "fullName", "Họ tên phải từ 2 đến 100 ký tự.");
    }
    if (userAccountRepository.existsByEmail(email)) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS, "Email đã được sử dụng trong hệ thống.");
    }

    Instant now = clock.instant();
    String tempPassword = generateTemporaryPassword();

    UserAccount account = new UserAccount();
    account.setEmail(email);
    account.setPasswordHash(passwordEncoder.encode(tempPassword));
    account.setFullName(fullName);
    account.setRole(UserAccountRole.MODERATOR);
    account.setStatus(UserAccountStatus.ACTIVE);
    account.setEmailVerifiedAt(now);
    account.setTermsAcceptedAt(now);
    account.setMustChangePassword(true);

    try {
      account = userAccountRepository.saveAndFlush(account);
    } catch (DataIntegrityViolationException ex) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_EMAIL_ALREADY_EXISTS, "Email đã được sử dụng trong hệ thống.");
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_MODERATOR_CREATED,
            AuditTargetType.USER_ACCOUNT,
            account.getId(),
            "Admin tạo tài khoản Moderator mới: " + email,
            null,
            Map.of(
                "email", account.getEmail(),
                "role", account.getRole().name(),
                "mustChangePassword", true)));

    String recipientEmail = account.getEmail();
    String recipientName = account.getFullName();
    runAfterCommit(() -> sendModeratorCredentialsEmail(recipientEmail, recipientName, tempPassword));

    return userAccountMapper.toResponse(account, avatarUrl(account));
  }

  /** UC11: thu hồi quyền Moderator (INACTIVE + deleted_at + thu hồi mọi refresh token). */
  @Override
  @Transactional
  public void revokeModerator(Long accountId) {
    UserAccount account = requireAccountForUpdate(accountId);
    if (account.getRole() != UserAccountRole.MODERATOR) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_ROLE_CHANGE_NOT_ALLOWED,
          "Chỉ có thể thu hồi quyền đối với tài khoản có vai trò MODERATOR.");
    }
    if (account.getStatus() == UserAccountStatus.INACTIVE
        || account.getStatus() == UserAccountStatus.DELETED) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_STATUS_INVALID,
          "Tài khoản Moderator này đã bị vô hiệu hoá hoặc xoá trước đó.");
    }

    UserAccountStatus previousStatus = account.getStatus();
    account.setStatus(UserAccountStatus.INACTIVE);
    account.setDeletedAt(clock.instant());
    account.setLockReason(null);
    account.setLockedAt(null);
    account.setLockedBy(null);
    userAccountRepository.saveAndFlush(account);

    authenticationService.revokeAllTokens(accountId);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_MODERATOR_REVOKED,
            AuditTargetType.USER_ACCOUNT,
            accountId,
            "Admin thu hồi quyền Moderator của tài khoản " + account.getEmail(),
            Map.of("status", previousStatus.name()),
            Map.of("status", UserAccountStatus.INACTIVE.name())));
  }

  /** UH-04, UC11: cấp lại mật khẩu tạm thời cho tài khoản FILM_LAB_OWNER đang ACTIVE. */
  @Override
  @Transactional
  public void resendLabOwnerCredentials(Long accountId) {
    UserAccount account = requireAccountForUpdate(accountId);
    if (account.getRole() != UserAccountRole.FILM_LAB_OWNER) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_ROLE_CHANGE_NOT_ALLOWED,
          "Chỉ hỗ trợ cấp lại thông tin đăng nhập cho tài khoản chủ Film Lab (FILM_LAB_OWNER).");
    }
    if (account.getStatus() != UserAccountStatus.ACTIVE) {
      throw new BusinessException(
          ErrorCode.ACCOUNT_STATUS_INVALID,
          "Chỉ có thể cấp lại thông tin đăng nhập cho tài khoản đang ở trạng thái ACTIVE.");
    }

    String tempPassword = generateTemporaryPassword();
    account.setPasswordHash(passwordEncoder.encode(tempPassword));
    account.setMustChangePassword(true);
    account.setFailedLoginCount((short) 0);
    account.setLoginLockedUntil(null);
    userAccountRepository.saveAndFlush(account);

    authenticationService.revokeAllTokens(accountId);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ACCOUNT_CREDENTIALS_RESENT,
            AuditTargetType.USER_ACCOUNT,
            accountId,
            "Admin cấp lại mật khẩu tạm thời cho chủ lab " + account.getEmail(),
            null,
            Map.of("mustChangePassword", true)));

    String recipientEmail = account.getEmail();
    String recipientName = account.getFullName();
    runAfterCommit(() -> sendLabOwnerCredentialsEmail(recipientEmail, recipientName, tempPassword));
  }

  private AdminAccountDetailResponse toDetailResponse(UserAccount account) {
    AdminAccountLabSummaryResponse lab =
        account.getRole() == UserAccountRole.FILM_LAB_OWNER
            ? adminAccountReader.findLabByOwner(account.getId()).orElse(null)
            : null;
    long openOrderCount =
        adminAccountReader.countOpenOrders(account.getId(), lab != null ? lab.id() : null);
    return toDetailResponse(account, lab, openOrderCount);
  }

  private AdminAccountDetailResponse toDetailResponse(
      UserAccount account, AdminAccountLabSummaryResponse lab, long openOrderCount) {
    long outstandingDebtVnd =
        lab != null ? adminAccountReader.sumOutstandingCommissionDebtVnd(lab.id()) : 0L;
    return new AdminAccountDetailResponse(
        account.getId(),
        account.getEmail(),
        account.getFullName(),
        account.getPhoneNumber(),
        avatarUrl(account),
        account.getRole(),
        account.getStatus(),
        account.getLockReason(),
        account.getLockedAt(),
        account.getLockedBy() != null ? account.getLockedBy().getId() : null,
        account.isMustChangePassword(),
        account.getEmailVerifiedAt(),
        account.getDeletedAt(),
        account.getCreatedAt(),
        account.getUpdatedAt(),
        lab,
        openOrderCount,
        outstandingDebtVnd);
  }

  private UserAccount requireAccount(Long accountId) {
    return userAccountRepository
        .findById(accountId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với id: " + accountId));
  }

  private UserAccount requireAccountForUpdate(Long accountId) {
    return userAccountRepository
        .findByIdForUpdate(accountId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy tài khoản với id: " + accountId));
  }

  private static String buildSearchPattern(String query) {
    if (query == null || query.isBlank()) {
      return null;
    }
    String trimmed = query.trim();
    if (trimmed.length() < MIN_QUERY_LENGTH || trimmed.length() > MAX_QUERY_LENGTH) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "q",
          "Từ khoá tìm kiếm phải từ "
              + MIN_QUERY_LENGTH
              + " đến "
              + MAX_QUERY_LENGTH
              + " ký tự.");
    }
    String escaped =
        trimmed
            .toLowerCase()
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_");
    return "%" + escaped + "%";
  }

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

  private static String generateTemporaryPassword() {
    char[] chars = new char[TEMP_PASSWORD_LENGTH];
    chars[0] = UPPER.charAt(SECURE_RANDOM.nextInt(UPPER.length()));
    chars[1] = LOWER.charAt(SECURE_RANDOM.nextInt(LOWER.length()));
    chars[2] = DIGITS.charAt(SECURE_RANDOM.nextInt(DIGITS.length()));
    chars[3] = SPECIAL.charAt(SECURE_RANDOM.nextInt(SPECIAL.length()));
    for (int i = 4; i < TEMP_PASSWORD_LENGTH; i++) {
      chars[i] = ALL_PASSWORD_CHARS.charAt(SECURE_RANDOM.nextInt(ALL_PASSWORD_CHARS.length()));
    }
    for (int i = chars.length - 1; i > 0; i--) {
      int j = SECURE_RANDOM.nextInt(i + 1);
      char temp = chars[i];
      chars[i] = chars[j];
      chars[j] = temp;
    }
    return new String(chars);
  }

  private void runAfterCommit(Runnable action) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              action.run();
            }
          });
    } else {
      action.run();
    }
  }

  private void sendModeratorCredentialsEmail(String email, String fullName, String tempPassword) {
    try {
      emailClient.send(
          email,
          "FilmLink - Tài khoản Moderator của bạn đã được tạo",
          "Xin chào "
              + fullName
              + ",\n\n"
              + "Quản trị viên đã tạo tài khoản Moderator trên hệ thống FilmLink cho bạn.\n"
              + "Email đăng nhập: "
              + email
              + "\n"
              + "Mật khẩu tạm thời: "
              + tempPassword
              + "\n\n"
              + "Vui lòng đăng nhập và đổi mật khẩu ngay ở lần đăng nhập đầu tiên.");
    } catch (RuntimeException ex) {
      log.warn("Không thể gửi email thông tin đăng nhập Moderator tới {}", email, ex);
    }
  }

  private void sendLabOwnerCredentialsEmail(String email, String fullName, String tempPassword) {
    try {
      emailClient.send(
          email,
          "FilmLink - Cấp lại mật khẩu tạm thời tài khoản Chủ Film Lab",
          "Xin chào "
              + fullName
              + ",\n\n"
              + "Quản trị viên đã cấp lại mật khẩu tạm thời cho tài khoản Chủ Film Lab của bạn.\n"
              + "Email đăng nhập: "
              + email
              + "\n"
              + "Mật khẩu tạm thời mới: "
              + tempPassword
              + "\n\n"
              + "Các phiên đăng nhập cũ đã bị thu hồi. Vui lòng đăng nhập và đổi mật khẩu ngay.");
    } catch (RuntimeException ex) {
      log.warn("Không thể gửi email cấp lại mật khẩu tạm thời tới {}", email, ex);
    }
  }
}
