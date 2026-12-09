package com.fa26se088.filmlink.entity.ai.enums;

/** UC78, BR-72: nguồn của gợi ý cân bằng màu ({@code ck_negative_conversions_balance_source}). */
public enum ColorBalanceSource {
  /** LLM vision gợi ý từ bản 512 px của ảnh trung tính. */
  AI,
  /** LLM lỗi, quá thời gian chờ hoặc chưa cấu hình: cân bằng trắng grey-world, kèm MSG29. */
  AUTO_WHITE_BALANCE,
  /** Âm bản đen trắng: không cân bằng màu ({@code temperature = tint = 0}). */
  NOT_APPLICABLE
}
