package com.fa26se088.filmlink.dto.common.profile;

/**
 * BR-71: nguồn của profile scan / in. Khớp {@code ck_film_rolls_scan_profile_source} và {@code
 * ck_order_print_lines_print_profile_source}.
 *
 * <ul>
 *   <li>{@link #AI}: AI đề xuất (kể cả khi Photographer đã chỉnh slider mà client vẫn gửi AI).
 *   <li>{@link #LAB_DEFAULT}: AI không khả dụng, dùng profile mặc định của lab.
 *   <li>{@link #NEUTRAL}: AI không khả dụng và lab chưa có mặc định, mọi giá trị 0, giấy LUSTRE.
 *   <li>{@link #MANUAL}: Photographer tự chỉnh.
 * </ul>
 */
public enum ProfileSource {
  AI,
  LAB_DEFAULT,
  NEUTRAL,
  MANUAL
}
