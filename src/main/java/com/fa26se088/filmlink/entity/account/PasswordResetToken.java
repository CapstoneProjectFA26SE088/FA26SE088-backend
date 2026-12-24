package com.fa26se088.filmlink.entity.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Token đặt lại mật khẩu dùng một lần ({@code password_reset_tokens}, SCR-03, AUD-01).
 *
 * <p>Chỉ lưu SHA-256 hex của token ngẫu nhiên trong {@link #tokenHash}; không bao giờ lưu bản gốc.
 */
@Getter
@Setter
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetToken {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_account_id", nullable = false)
  private UserAccount userAccount;

  @Column(name = "token_hash", nullable = false, length = 64, unique = true)
  private String tokenHash;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "consumed_at")
  private Instant consumedAt;

  @Column(name = "invalidated_at")
  private Instant invalidatedAt;

  /** Token còn hiệu lực và chưa bị tiêu thụ hoặc vô hiệu hoá tại thời điểm {@code now}. */
  public boolean isUsableAt(Instant now) {
    return consumedAt == null && invalidatedAt == null && expiresAt.isAfter(now);
  }
}
