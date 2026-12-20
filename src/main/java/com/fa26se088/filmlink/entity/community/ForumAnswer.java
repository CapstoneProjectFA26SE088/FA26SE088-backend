package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Câu trả lời của một thread Forum (ERD #44, UC41), bảng {@code forum_answers}; chỉ một cấp. */
@Getter
@Setter
@Entity
@Table(name = "forum_answers")
public class ForumAnswer extends BaseEntity {

  @Column(name = "forum_thread_id", nullable = false)
  private Long forumThreadId;

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Column(name = "content", nullable = false, length = 5000)
  private String content;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentStatus status = ContentStatus.VISIBLE;
}
