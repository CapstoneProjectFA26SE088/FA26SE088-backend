package com.fa26se088.filmlink.service.account.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.account.request.CreateModeratorRequest;
import com.fa26se088.filmlink.dto.account.request.LockAccountRequest;
import com.fa26se088.filmlink.dto.account.response.AdminAccountDetailResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountLabSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.account.UserAccountMapper;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.account.event.AccountLockedEvent;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UserAccountAdminServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-24T08:00:00Z");

  @Mock private UserAccountRepository userAccountRepository;
  @Mock private AdminAccountReader adminAccountReader;
  @Mock private AuthenticationService authenticationService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private PasswordEncoder passwordEncoder;
  @Mock private EmailClient emailClient;
  @Mock private StorageClient storageClient;

  private UserAccountAdminServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new UserAccountAdminServiceImpl(
            userAccountRepository,
            adminAccountReader,
            authenticationService,
            auditLogService,
            eventPublisher,
            passwordEncoder,
            emailClient,
            storageClient,
            new UserAccountMapper(),
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("P02-01 listAccounts với từ khoá 1 ký tự trả 400 VALIDATION_ERROR")
  void listAccounts_singleCharQuery_throwsValidationError() {
    assertThatThrownBy(() -> service.listAccounts("a", null, null, PageRequest.of(0, 20)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("P02-02 lockAccount tự khoá chính mình trả 409 ACCOUNT_SELF_LOCK_NOT_ALLOWED")
  void lockAccount_selfLock_throwsConflict() {
    assertThatThrownBy(
            () ->
                service.lockAccount(
                    1L, new LockAccountRequest("Lý do khoá hợp lệ đủ 10 ký tự", true), 1L))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.ACCOUNT_SELF_LOCK_NOT_ALLOWED);
  }

  @Test
  @DisplayName("P02-03 lockAccount chủ lab có đơn mở chưa xác nhận trả 409 kèm openOrderCount")
  void lockAccount_labOwnerWithOpenOrdersNotConfirmed_throwsConfirmationRequired() {
    UserAccount owner = account(20L, UserAccountRole.FILM_LAB_OWNER, UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(owner));
    when(adminAccountReader.findLabByOwner(20L))
        .thenReturn(Optional.of(new AdminAccountLabSummaryResponse(50L, "Lab A", true)));
    when(adminAccountReader.countOpenOrders(20L, 50L)).thenReturn(3L);

    assertThatThrownBy(
            () ->
                service.lockAccount(
                    20L, new LockAccountRequest("Vi phạm chính sách vận hành lab", false), 1L))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            ex -> {
              BusinessException be = (BusinessException) ex;
              assertThat(be.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_LOCK_CONFIRMATION_REQUIRED);
              assertThat(be.getProperties()).containsEntry("openOrderCount", 3L);
            });
  }

  @Test
  @DisplayName("P02-04 lockAccount & unlockAccount phát AccountLockedEvent / AccountUnlockedEvent")
  void lockAndUnlock_publishEventsAndRevokeTokens() {
    UserAccount user = account(10L, UserAccountRole.PHOTOGRAPHER, UserAccountStatus.ACTIVE);
    UserAccount adminRef = account(1L, UserAccountRole.ADMIN, UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(user));
    when(userAccountRepository.getReferenceById(1L)).thenReturn(adminRef);
    when(userAccountRepository.saveAndFlush(any(UserAccount.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(adminAccountReader.countOpenOrders(10L, null)).thenReturn(0L);

    AdminAccountDetailResponse locked =
        service.lockAccount(
            10L, new LockAccountRequest("Tài khoản có hành vi gian lận đơn hàng", false), 1L);

    assertThat(locked.status()).isEqualTo(UserAccountStatus.LOCKED);
    assertThat(locked.lockedAt()).isEqualTo(FIXED_NOW);
    verify(authenticationService).revokeAllTokens(10L);
    verify(eventPublisher).publishEvent(new AccountLockedEvent(10L, 1L));

    AdminAccountDetailResponse unlocked = service.unlockAccount(10L, 1L);
    assertThat(unlocked.status()).isEqualTo(UserAccountStatus.ACTIVE);
    assertThat(unlocked.lockReason()).isNull();
    verify(eventPublisher).publishEvent(new AccountUnlockedEvent(10L, 1L));
  }

  @Test
  @DisplayName("P02-05 createModerator tạo MODERATOR ACTIVE + mustChangePassword + gửi email")
  void createModerator_createsAccountAndEmailsTempPassword() {
    when(userAccountRepository.existsByEmail("mod@filmlink.vn")).thenReturn(false);
    when(passwordEncoder.encode(any(CharSequence.class))).thenReturn("encoded-temp");
    when(userAccountRepository.saveAndFlush(any(UserAccount.class)))
        .thenAnswer(
            inv -> {
              UserAccount saved = inv.getArgument(0);
              ReflectionTestUtils.setField(saved, "id", 99L);
              return saved;
            });

    UserAccountResponse response =
        service.createModerator(new CreateModeratorRequest("MOD@filmlink.vn", "Nguyễn Mod"));

    assertThat(response.id()).isEqualTo(99L);
    assertThat(response.email()).isEqualTo("mod@filmlink.vn");
    assertThat(response.role()).isEqualTo(UserAccountRole.MODERATOR);
    assertThat(response.status()).isEqualTo(UserAccountStatus.ACTIVE);
    verify(emailClient).send(eq("mod@filmlink.vn"), contains("Moderator"), contains("Mật khẩu"));
  }

  @Test
  @DisplayName("P02-06 revokeModerator không phải MODERATOR trả 422 ACCOUNT_ROLE_CHANGE_NOT_ALLOWED")
  void revokeModerator_nonModerator_throws422() {
    UserAccount user = account(12L, UserAccountRole.PHOTOGRAPHER, UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(user));

    assertThatThrownBy(() -> service.revokeModerator(12L))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.ACCOUNT_ROLE_CHANGE_NOT_ALLOWED);
  }

  @Test
  @DisplayName("P02-07 revokeModerator đặt INACTIVE + deleted_at và thu hồi token")
  void revokeModerator_setsInactiveAndDeletedAt() {
    UserAccount mod = account(15L, UserAccountRole.MODERATOR, UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByIdForUpdate(15L)).thenReturn(Optional.of(mod));

    service.revokeModerator(15L);

    assertThat(mod.getStatus()).isEqualTo(UserAccountStatus.INACTIVE);
    assertThat(mod.getDeletedAt()).isEqualTo(FIXED_NOW);
    verify(authenticationService).revokeAllTokens(15L);
  }

  @Test
  @DisplayName("P02-08 resendLabOwnerCredentials chỉ cho phép FILM_LAB_OWNER đang ACTIVE")
  void resendLabOwnerCredentials_validatesRoleAndResetsPassword() {
    UserAccount owner = account(21L, UserAccountRole.FILM_LAB_OWNER, UserAccountStatus.ACTIVE);
    when(userAccountRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(owner));
    when(passwordEncoder.encode(any(CharSequence.class))).thenReturn("new-hash");

    service.resendLabOwnerCredentials(21L);

    assertThat(owner.isMustChangePassword()).isTrue();
    verify(authenticationService).revokeAllTokens(21L);
    verify(emailClient).send(eq("user21@example.com"), contains("Chủ Film Lab"), contains("Mật khẩu"));
  }

  private static UserAccount account(
      Long id, UserAccountRole role, UserAccountStatus status) {
    UserAccount account = new UserAccount();
    ReflectionTestUtils.setField(account, "id", id);
    account.setEmail("user" + id + "@example.com");
    account.setPasswordHash("hash");
    account.setFullName("User " + id);
    account.setRole(role);
    account.setStatus(status);
    account.setTermsAcceptedAt(FIXED_NOW);
    return account;
  }
}
