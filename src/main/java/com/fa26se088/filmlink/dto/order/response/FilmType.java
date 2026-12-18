package com.fa26se088.filmlink.dto.order.response;

/**
 * UC20, UC22 (N-05): bản chất của phim, suy ra từ mã quy trình tráng ({@code film_processes.code}).
 * Danh mục dòng phim chưa có cột loại phim nên phim đen trắng tráng C-41 (Ilford XP2) ra {@code
 * COLOR_NEGATIVE}.
 */
public enum FilmType {
  COLOR_NEGATIVE,
  COLOR_REVERSAL,
  BW_NEGATIVE,
  BW_REVERSAL,
  MOTION_PICTURE_NEGATIVE,
  /** Quy trình Admin thêm sau, chưa có trong bảng ánh xạ. */
  OTHER
}
