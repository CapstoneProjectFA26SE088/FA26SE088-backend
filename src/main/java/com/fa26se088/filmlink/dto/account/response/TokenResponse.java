package com.fa26se088.filmlink.dto.account.response;

/**
 * Cặp token cấp khi đăng nhập, xác thực email hoặc refresh (NFR-SEC-01).
 *
 * @param tokenType luôn là {@code Bearer}
 * @param expiresIn số giây còn hiệu lực của access token
 * @param mustChangePassword {@code true} nếu tài khoản cần đổi mật khẩu tạm ở lần đăng nhập đầu
 */
public record TokenResponse(
    String accessToken,
    String refreshToken,
    String tokenType,
    long expiresIn,
    boolean mustChangePassword) {

  /** Constructor tương thích ngược với mặc định {@code mustChangePassword = false}. */
  public TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {
    this(accessToken, refreshToken, tokenType, expiresIn, false);
  }
}
