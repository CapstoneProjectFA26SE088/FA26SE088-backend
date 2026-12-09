package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import java.time.Instant;

/** Thông tin tài khoản trả cho client. Không chứa mật khẩu hay token (NFR-PRI-04). */
public record UserAccountResponse(
    Long id,
    String email,
    String fullName,
    String phoneNumber,
    String avatarBlobKey,
    UserAccountRole role,
    UserAccountStatus status,
    Instant emailVerifiedAt,
    Instant createdAt,
    boolean mustChangePassword) {

  /** Constructor tương thích ngược không truyền {@code mustChangePassword}. */
  public UserAccountResponse(
      Long id,
      String email,
      String fullName,
      String phoneNumber,
      String avatarBlobKey,
      UserAccountRole role,
      UserAccountStatus status,
      Instant emailVerifiedAt,
      Instant createdAt) {
    this(
        id,
        email,
        fullName,
        phoneNumber,
        avatarBlobKey,
        role,
        status,
        emailVerifiedAt,
        createdAt,
        false);
  }

  /**
   * Constructor tương thích ngược không truyền {@code avatarBlobKey} và {@code mustChangePassword}.
   */
  public UserAccountResponse(
      Long id,
      String email,
      String fullName,
      String phoneNumber,
      UserAccountRole role,
      UserAccountStatus status,
      Instant emailVerifiedAt,
      Instant createdAt) {
    this(id, email, fullName, phoneNumber, null, role, status, emailVerifiedAt, createdAt, false);
  }
}
