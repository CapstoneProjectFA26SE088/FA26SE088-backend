package com.fa26se088.filmlink.entity.ai.enums;

/** Trạng thái hồ sơ giả lập của một dòng phim ({@code film_stock_profiles.status}, BR-70). */
public enum FilmStockProfileStatus {
  /** Dùng được để giả lập; dòng phim hiện trong dropdown. */
  ACTIVE,
  /** Tạm tắt: giả lập dòng phim này trả MSG41. */
  DISABLED
}
