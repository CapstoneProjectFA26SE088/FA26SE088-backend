package com.fa26se088.filmlink.entity.moderation;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ModerationDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * Một quyết định của Moderator (UC50, BR-32), bảng {@code moderation_actions}.
 *
 * <p>Append-only: không có {@code updated_at} nên <b>không</b> kế thừa {@code BaseEntity}, không có
 * setter. {@link Immutable}: Hibernate không phát UPDATE; DB có trigger {@code
 * moderation_actions_append_only} chặn UPDATE / DELETE. Hoàn tác (UH-31) là một dòng {@link
 * ModerationDecision#RESTORE} mới trỏ về dòng gốc qua {@link #revertsActionId}.
 */
@Getter
@Builder
@Entity
@Immutable
@Table(name = "moderation_actions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ModerationAction {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Enumerated(EnumType.STRING)
  @Column(name = "target_type", nullable = false, length = 30, updatable = false)
  private ModeratableContentType targetType;

  @Column(name = "target_id", nullable = false, updatable = false)
  private Long targetId;

  @Enumerated(EnumType.STRING)
  @Column(name = "decision", nullable = false, length = 20, updatable = false)
  private ModerationDecision decision;

  /** 10–500 ký tự khi HIDE / REMOVE / RESTORE. */
  @Column(name = "reason", length = 500, updatable = false)
  private String reason;

  @Column(name = "content_author_account_id", nullable = false, updatable = false)
  private Long contentAuthorAccountId;

  /** Hình phạt thực tế đã áp, sau khi tự nâng mức (UH-30). */
  @Enumerated(EnumType.STRING)
  @Column(name = "author_sanction", nullable = false, length = 20, updatable = false)
  private AuthorSanction authorSanction;

  @Column(name = "reverts_action_id", updatable = false)
  private Long revertsActionId;

  @Column(name = "moderator_account_id", nullable = false, updatable = false)
  private Long moderatorAccountId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;
}
