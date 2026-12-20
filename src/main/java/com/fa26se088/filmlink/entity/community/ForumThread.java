package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * Thread của Forum (ERD #43, UC41), bảng {@code forum_threads}.
 *
 * <p>{@link #acceptedAnswerId}, {@link #lockedAt}, {@link #lockedByAccountId} không có setter: chỉ
 * đổi qua câu lệnh của {@code ForumThreadRepository}, để {@code updated_at} chỉ đổi khi nội dung
 * hoặc trạng thái đổi. Cổng kiểm duyệt dùng {@code updated_at} để nhận ra nội dung đã bị sửa.
 */
@Getter
@Setter
@Entity
@Table(name = "forum_threads")
public class ForumThread extends BaseEntity {

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Column(name = "title", nullable = false, length = 200)
  private String title;

  @Column(name = "content", nullable = false, length = 5000)
  private String content;

  @Enumerated(EnumType.STRING)
  @Column(name = "topic", nullable = false, length = 30)
  private ForumTopic topic;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentStatus status = ContentStatus.VISIBLE;

  @Setter(AccessLevel.NONE)
  @Column(name = "accepted_answer_id", insertable = false, updatable = false)
  private Long acceptedAnswerId;

  @Setter(AccessLevel.NONE)
  @Column(name = "locked_at", insertable = false, updatable = false)
  private Instant lockedAt;

  @Setter(AccessLevel.NONE)
  @Column(name = "locked_by_account_id", insertable = false, updatable = false)
  private Long lockedByAccountId;

  /** UC41: thread đã khoá thì không nhận câu trả lời mới và không sửa được. */
  public boolean isLocked() {
    return lockedAt != null;
  }
}
