package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import com.fa26se088.filmlink.utils.TextUtils;
import java.util.List;
import java.util.Map;

/** Lỗi 400 theo trường, cùng dạng {@code errors[]} với Bean Validation. */
final class ModerationErrors {

  private static final int MIN_REASON_LENGTH = 10;

  private ModerationErrors() {}

  static BusinessException field(String field, String message) {
    return new BusinessException(
        ErrorCode.VALIDATION_ERROR,
        message,
        Map.of("errors", List.of(new FieldViolation(field, message))));
  }

  /** Lý do tối thiểu 10 ký tự sau khi bỏ khoảng trắng hai đầu; tối đa do Bean Validation kiểm. */
  static String requireReason(String reason) {
    String stripped = reason == null ? "" : reason.strip();
    if (TextUtils.length(stripped) < MIN_REASON_LENGTH) {
      throw field("reason", "Lý do từ 10 tới 500 ký tự.");
    }
    return stripped;
  }
}
