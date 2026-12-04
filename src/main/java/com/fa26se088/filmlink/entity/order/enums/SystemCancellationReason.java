package com.fa26se088.filmlink.entity.order.enums;

/**
 * Lý do hệ thống (job, sự kiện của domain khác) huỷ Service Order, dùng cho {@code
 * ServiceOrderService#cancelBySystem}. Không lưu thành cột riêng: {@link #label()} được ghi vào
 * {@code service_orders.cancellation_reason} và nội dung thông báo.
 */
public enum SystemCancellationReason {
  /** UH-18: đơn ONLINE chưa thanh toán sau {@code UNPAID_ORDER_AUTO_CANCEL_HOURS}. */
  PAYMENT_EXPIRED("Đơn chưa được thanh toán trong thời hạn cho phép"),
  /** BR-39: lab không xác nhận / từ chối đơn đúng hạn. */
  LAB_NO_RESPONSE("Film Lab không phản hồi đơn trong thời hạn cho phép"),
  /** Khách không mang / gửi phim tới lab đúng hạn. */
  FILM_NOT_DELIVERED("Phim không được giao tới Film Lab trong thời hạn cho phép"),
  /** UH-51: không còn máy tương thích để xử lý đơn. */
  NO_COMPATIBLE_MACHINE("Film Lab không còn máy tương thích để xử lý đơn"),
  /** UC72: khách chọn huỷ khi ngày hẹn trả mới vượt thời hạn cam kết. */
  SCHEDULE_CHANGE_DECLINED("Khách chọn huỷ đơn vì ngày hẹn trả mới vượt thời hạn cam kết"),
  /** UH-25: lab nhận 0 cuộn. */
  ZERO_ROLLS_RECEIVED("Film Lab không nhận được cuộn phim nào của đơn");

  private final String label;

  SystemCancellationReason(String label) {
    this.label = label;
  }

  /** Câu mô tả tiếng Việt ghi vào {@code cancellation_reason} và thông báo. */
  public String label() {
    return label;
  }
}
