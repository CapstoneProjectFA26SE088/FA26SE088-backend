package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.repository.moderation.ModerationActionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** UH-30: hình phạt đã có của tác giả và quy tắc tự nâng mức. */
@Component
@RequiredArgsConstructor
class AuthorSanctionPolicy {

  /** Cửa sổ tính tái phạm và tính trọng số người báo cáo. */
  static final Duration WINDOW = Duration.ofDays(90);

  private final ModerationActionRepository actionRepository;
  private final Clock clock;

  /** Hình phạt trong 90 ngày, chưa bị hoàn tác. */
  List<AuthorSanction> findSanctionsInForce(Long authorId) {
    return actionRepository.findSanctionsInForce(authorId, windowStart());
  }

  Instant windowStart() {
    return clock.instant().minus(WINDOW);
  }

  /**
   * Chỉ WARNING được tự nâng: đã có LOCK → LOCK_30_DAYS, đã có WARNING → LOCK_7_DAYS. Tài khoản
   * Moderator không khoá được thì luôn giữ WARNING.
   */
  static AuthorSanction escalate(
      AuthorSanction requested, UserAccountRole authorRole, List<AuthorSanction> previous) {
    if (requested != AuthorSanction.WARNING || !isLockable(authorRole)) {
      return requested;
    }
    if (previous.stream().anyMatch(AuthorSanction::isLock)) {
      return AuthorSanction.LOCK_30_DAYS;
    }
    return previous.contains(AuthorSanction.WARNING)
        ? AuthorSanction.LOCK_7_DAYS
        : AuthorSanction.WARNING;
  }

  /**
   * BR-15: khoá chủ lab làm đứng các đơn đang xử lý nên là việc của Admin. Tài khoản Moderator và
   * Admin (bình luận được trên Photo Feed) cũng chỉ Admin khoá.
   */
  static boolean isLockable(UserAccountRole role) {
    return role == UserAccountRole.PHOTOGRAPHER || role == UserAccountRole.PHOTOGRAPHY_EXPERT;
  }
}
