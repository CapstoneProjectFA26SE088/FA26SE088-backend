package com.fa26se088.filmlink.entity.moderation.enums;

import java.time.Duration;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** UC50: hình phạt tác giả ({@code ck_moderation_actions_sanction}). */
@Getter
@RequiredArgsConstructor
public enum AuthorSanction {
  NONE(null),
  WARNING(null),
  LOCK_7_DAYS(Duration.ofDays(7)),
  LOCK_30_DAYS(Duration.ofDays(30));

  /** Thời gian khoá tạm; null khi hình phạt không khoá tài khoản. */
  private final Duration lockDuration;

  public boolean isLock() {
    return lockDuration != null;
  }
}
