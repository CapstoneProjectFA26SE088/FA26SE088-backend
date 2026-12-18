package com.fa26se088.filmlink.dto.order.response;

/**
 * UC20, UC22 (N-05): mã cảnh báo của một cuộn phim. Thứ tự khai báo là thứ tự trả ra trong {@code
 * film.warnings[]}.
 */
public enum FilmRollWarningCode {
  /** Quy trình của gói khác quy trình mặc định của dòng phim; đặt được nếu khách xác nhận. */
  CROSS_PROCESS,
  /** Quy trình của gói làm hỏng phim hoặc hoá chất của lab; không đặt được. */
  INCOMPATIBLE_PROCESS,
  /** Chụp ở ISO cao hơn ISO danh định nhưng yêu cầu push chưa đủ. */
  UNDEREXPOSED_NOT_PUSHED,
  /** Dòng phim gõ tự do: không kiểm được ISO và quy trình. */
  FREE_TEXT_STOCK
}
