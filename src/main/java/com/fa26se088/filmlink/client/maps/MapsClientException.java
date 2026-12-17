package com.fa26se088.filmlink.client.maps;

import lombok.Getter;

/**
 * Gọi dịch vụ bản đồ thất bại.
 *
 * <p>Message được che API key ngay khi tạo. Không gắn {@code cause}: thông điệp của lỗi mạng gốc có
 * thể chứa nguyên URL kèm key, in stack trace là lộ key.
 */
@Getter
public class MapsClientException extends RuntimeException {

  private final Reason reason;

  public MapsClientException(Reason reason, String message) {
    super(ApiKeyMasker.mask(message));
    this.reason = reason;
  }

  /** Loại lỗi, để service chọn {@code ErrorCode}. */
  public enum Reason {
    /** Nhà cung cấp từ chối key (HTTP 401/403, {@code REQUEST_DENIED}). */
    ACCESS_DENIED,
    /** Nhà cung cấp đang chọn không có chức năng này. */
    UNSUPPORTED,
    /** Timeout, lỗi mạng, 5xx, hết hạn mức, response không đọc được. */
    UPSTREAM_ERROR
  }
}
