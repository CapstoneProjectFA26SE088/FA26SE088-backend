package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import java.util.List;
import java.util.Map;

/** Lỗi 400 theo trường, cùng dạng {@code errors[]} với Bean Validation. */
final class CommunityErrors {

  private CommunityErrors() {}

  static BusinessException field(String field, String message) {
    return field(ErrorCode.VALIDATION_ERROR, field, message);
  }

  static BusinessException field(ErrorCode errorCode, String field, String message) {
    return new BusinessException(
        errorCode, message, Map.of("errors", List.of(new FieldViolation(field, message))));
  }

  /** MSG08: ảnh sai định dạng hoặc quá dung lượng. */
  static BusinessException invalidImage(String field, String message) {
    return new BusinessException(
        ErrorCode.VALIDATION_ERROR,
        message,
        Map.of("errors", List.of(new FieldViolation(field, message)), "messageCode", "MSG08"));
  }
}
