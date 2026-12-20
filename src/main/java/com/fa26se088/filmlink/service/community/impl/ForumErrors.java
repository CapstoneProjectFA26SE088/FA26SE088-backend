package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;

/** Lỗi dùng chung của thread và câu trả lời (UC41). */
final class ForumErrors {

  private ForumErrors() {}

  static BusinessException threadNotFound() {
    return new BusinessException(ErrorCode.FORUM_THREAD_NOT_FOUND, "Không tìm thấy chủ đề.");
  }

  static BusinessException answerNotFound() {
    return new BusinessException(ErrorCode.FORUM_ANSWER_NOT_FOUND, "Không tìm thấy câu trả lời.");
  }

  static BusinessException contentHidden(String message) {
    return new BusinessException(ErrorCode.FORUM_CONTENT_NOT_VISIBLE, message);
  }

  static BusinessException threadLocked() {
    return new BusinessException(
        ErrorCode.FORUM_THREAD_LOCKED, "Chủ đề đã bị khoá, không trả lời hay chỉnh sửa được.");
  }
}
