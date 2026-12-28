package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import java.net.URI;
import java.time.Instant;

/**
 * Thông tin tài khoản trả cho client. Không chứa mật khẩu hay token (NFR-PRI-04).
 *
 * @param avatarUrl link ảnh đại diện có chữ ký và có thời hạn (NFR-PRI-02); {@code null} nếu chưa có
 *     ảnh. Client dùng để hiển thị, không lưu lại.
 * @param inAppNotificationEnabled đang nhận thông báo trong ứng dụng
 * @param emailNotificationEnabled đang nhận thông báo qua email
 * @param pushNotificationEnabled đang nhận thông báo đẩy
 */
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
    boolean mustChangePassword,
    URI avatarUrl,
    boolean inAppNotificationEnabled,
    boolean emailNotificationEnabled,
    boolean pushNotificationEnabled,
    URI coverUrl) {

  /** Constructor tương thích ngược không truyền {@code coverUrl}. */
  public UserAccountResponse(
      Long id,
      String email,
      String fullName,
      String phoneNumber,
      String avatarBlobKey,
      UserAccountRole role,
      UserAccountStatus status,
      Instant emailVerifiedAt,
      Instant createdAt,
      boolean mustChangePassword,
      URI avatarUrl,
      boolean inAppNotificationEnabled,
      boolean emailNotificationEnabled,
      boolean pushNotificationEnabled) {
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
        mustChangePassword,
        avatarUrl,
        inAppNotificationEnabled,
        emailNotificationEnabled,
        pushNotificationEnabled,
        null);
  }

  /**
   * Constructor tương thích ngược không truyền {@code mustChangePassword}, {@code avatarUrl} và các
   * cờ thông báo (mặc định bật, giống entity).
   */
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
        false,
        null,
        true,
        true,
        true);
  }

  /**
   * Constructor tương thích ngược không truyền {@code avatarBlobKey}, {@code mustChangePassword},
   * {@code avatarUrl} và các cờ thông báo.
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
    this(id, email, fullName, phoneNumber, null, role, status, emailVerifiedAt, createdAt);
  }
}
