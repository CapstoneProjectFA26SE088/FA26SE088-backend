package com.fa26se088.filmlink.entity.ai.enums;

/** UC57: kết quả LLM xác nhận lại ảnh bị thuật toán gắn cờ mờ hoặc sai phơi sáng. */
public enum ScanQualityLlmVerdict {
  /** Ảnh không có lỗi mờ hay phơi sáng nên không gửi LLM. */
  NOT_APPLICABLE,
  /** LLM đồng ý đây là lỗi lab nên kiểm tra lại. */
  CONFIRMED,
  /** LLM cho rằng không phải lỗi (hạt phim, low-key / high-key, cảnh đêm, sương). */
  DISMISSED,
  /** Chưa xác nhận được (tắt, chưa cấu hình, hết hạn mức, lỗi gọi, JSON hỏng); vẫn cảnh báo. */
  UNVERIFIED
}
