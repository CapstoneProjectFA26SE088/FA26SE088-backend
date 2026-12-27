package com.fa26se088.filmlink.service.notification;

import com.fa26se088.filmlink.dto.notification.response.NotificationResponse;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Service xử lý thông báo của hệ sinh thái FilmLink (UC04).
 *
 * <p>Căn cứ thiết kế:
 * <ul>
 *   <li><b>UC04 (Receive notifications):</b> Người dùng nhận thông báo hệ thống về đơn hàng, tài khoản,
 *       kiểm duyệt và thanh toán.
 *   <li><b>Kênh:</b> thông báo trong app lưu ở bảng {@code notifications}, email gửi qua {@code
 *       EmailClient}. Chưa có push notification.
 *   <li><b>Quy tắc BR / User Preference:</b> Tôn trọng {@code is_in_app_notification_enabled} và
 *       {@code is_email_notification_enabled} của người dùng: tắt kênh nào thì không nhận ở kênh đó.
 *       Riêng email cảnh báo bảo mật luôn được gửi.
 * </ul>
 */
public interface NotificationService {

  /**
   * Gửi thông báo trong app và qua email, mỗi kênh theo cấu hình của người nhận.
   *
   * @param accountId ID tài khoản người nhận
   * @param type loại thông báo (bảo mật, đơn hàng, thanh toán, kiểm duyệt...)
   * @param title tiêu đề thông báo (dùng làm subject email)
   * @param body nội dung thông báo chính
   * @param link liên kết hành động hoặc chi tiết (nếu có, có thể {@code null})
   */
  void notify(Long accountId, NotificationType type, String title, String body, String link);

  /**
   * Chỉ lưu thông báo trong app, không gửi email; ghi trong transaction của người gọi nếu có. Người
   * nhận đã tắt thông báo trong app thì bỏ qua; có {@code event.unreadMerge()} thì gộp vào thông báo
   * chưa đọc cùng nhóm, nếu còn.
   */
  void notifyInApp(NotificationEvent event);

  /** Thông báo của chính tài khoản, mới nhất trước. */
  Page<NotificationResponse> list(Long accountId, boolean unreadOnly, Pageable pageable);

  /** Số thông báo chưa đọc của tài khoản. */
  long unreadCount(Long accountId);

  /**
   * Đánh dấu đã đọc; đã đọc rồi thì trả nguyên. Id của người khác trả {@code
   * NOTIFICATION_NOT_FOUND}.
   */
  NotificationResponse markRead(Long notificationId, Long accountId);

  /** Đánh dấu mọi thông báo chưa đọc là đã đọc; trả số dòng đã cập nhật. */
  int markAllRead(Long accountId);
}
