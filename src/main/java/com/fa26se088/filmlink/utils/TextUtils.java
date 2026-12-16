package com.fa26se088.filmlink.utils;

/** Xử lý chuỗi hiển thị. */
public final class TextUtils {

  private TextUtils() {}

  /** Gộp khoảng trắng, cắt còn {@code maxLength} ký tự (code point), tính cả dấu "…". */
  public static String excerpt(String content, int maxLength) {
    String text = content.strip().replaceAll("\\s+", " ");
    if (text.codePointCount(0, text.length()) <= maxLength) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, maxLength - 1)).stripTrailing() + "…";
  }

  /** Số ký tự như {@code char_length} của PostgreSQL. */
  public static int length(String text) {
    return text.codePointCount(0, text.length());
  }
}
