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

/** Bình luận của bài Photo Feed (ERD #42, UC39), bảng {@code photo_feed_comments}. */
@Getter
@Setter
@Entity
@Table(name = "photo_feed_comments")
public class Comment extends BaseEntity {

  @Column(name = "photo_feed_post_id", nullable = false)
  private Long photoFeedPostId;

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Column(name = "content", nullable = false, length = 1000)
  private String content;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentStatus status = ContentStatus.VISIBLE;
}
