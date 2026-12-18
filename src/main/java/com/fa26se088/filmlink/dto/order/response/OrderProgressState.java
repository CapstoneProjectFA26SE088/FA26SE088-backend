package com.fa26se088.filmlink.dto.order.response;

/** UC22 (N-10): trạng thái của một bước hoặc một công đoạn trong cây tiến trình đơn. */
public enum OrderProgressState {
  DONE,
  CURRENT,
  UPCOMING,
  /** Đơn này không có bước đó (trả tại lab, không phát sinh trả thêm). */
  SKIPPED,
  /** Đơn bị huỷ hoặc bị lab từ chối trước khi xong bước này. */
  CANCELLED
}
