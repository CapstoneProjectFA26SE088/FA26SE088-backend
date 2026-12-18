package com.fa26se088.filmlink.utils;

import java.util.regex.Pattern;

/** Chuẩn hoá số điện thoại Việt Nam người dùng nhập. */
public final class PhoneUtils {

  /** Số đã chuẩn hoá: 0 và 9–10 chữ số. */
  public static final String VN_PHONE_REGEX = "0[0-9]{9,10}";

  /** Khoảng trắng (kể cả loại không ngắt dòng), dấu chấm, các loại gạch ngang, ngoặc tròn. */
  private static final Pattern SEPARATORS = Pattern.compile("[\\s\\p{Z}.\\p{Pd}()]+");

  private PhoneUtils() {}

  /**
   * Bỏ ký tự phân cách rồi đổi tiền tố {@code +84} (hoặc {@code +840}, cách viết "+84 (0)…") thành
   * {@code 0}. Không kiểm định dạng: ký tự lạ được giữ nguyên để {@link #VN_PHONE_REGEX} từ chối.
   */
  public static String normalizeVn(String value) {
    if (value == null) {
      return null;
    }
    return SEPARATORS.matcher(value).replaceAll("").replaceFirst("^\\+840?", "0");
  }
}
