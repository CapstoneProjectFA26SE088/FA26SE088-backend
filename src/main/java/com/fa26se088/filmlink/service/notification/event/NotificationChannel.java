package com.fa26se088.filmlink.service.notification.event;

/** Kênh gửi của một {@link NotificationEvent} (UC04). */
public enum NotificationChannel {
  /** Mặc định: lưu trong app và gửi email, sau khi transaction của nơi phát đã commit. */
  IN_APP_AND_EMAIL,
  /**
   * Chỉ lưu trong app, cho việc xảy ra dày như lượt thích, bình luận. Ghi trong chính transaction
   * của nơi phát nên không chiếm thêm kết nối DB.
   */
  IN_APP_ONLY
}
