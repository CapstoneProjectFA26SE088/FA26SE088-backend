package com.fa26se088.filmlink.entity.moderation;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Khoá tạm tài khoản 7 / 30 ngày (UC50), bảng {@code account_suspensions}. Khác {@code
 * user_accounts.status = LOCKED} (Admin khoá, UC11) và {@code login_locked_until} (sai mật khẩu).
 * Domain account đọc bảng này khi đăng nhập và refresh.
 */
@Getter
@Entity
@Table(name = "account_suspensions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountSuspension extends BaseEntity {

  @Column(name = "user_account_id", nullable = false, updatable = false)
  private Long userAccountId;

  @Column(name = "moderation_action_id", nullable = false, updatable = false)
  private Long moderationActionId;

  @Column(name = "reason", nullable = false, length = 500, updatable = false)
  private String reason;

  @Column(name = "starts_at", nullable = false, updatable = false)
  private Instant startsAt;

  @Column(name = "ends_at", nullable = false, updatable = false)
  private Instant endsAt;

  @Column(name = "lifted_at")
  private Instant liftedAt;

  @Column(name = "lifted_by_account_id")
  private Long liftedByAccountId;

  public AccountSuspension(ModerationAction action, Instant endsAt) {
    this.userAccountId = action.getContentAuthorAccountId();
    this.moderationActionId = action.getId();
    this.reason = action.getReason();
    this.startsAt = action.getCreatedAt();
    this.endsAt = endsAt;
  }

  /** UH-31: gỡ sớm khi quyết định bị hoàn tác. */
  public void lift(Long moderatorId, Instant now) {
    this.liftedAt = now;
    this.liftedByAccountId = moderatorId;
  }
}
