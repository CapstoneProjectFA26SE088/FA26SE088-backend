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

/**
 * Bài Photo Feed (ERD #41, UC39), bảng {@code photo_feed_posts}. Phim chọn từ danh mục <b>hoặc</b>
 * gõ tay, không cả hai ({@code ck_photo_feed_posts_stock}).
 *
 * <p>Bài PR của lab là bài có {@link #filmLabId} là lab do chính {@link #authorAccountId} làm chủ;
 * không có cột riêng. Lượt thích là bảng nối {@code photo_feed_post_likes}, không có entity
 * (docs/db
 * README mục 6).
 */
@Getter
@Setter
@Entity
@Table(name = "photo_feed_posts")
public class PhotoFeedPost extends BaseEntity {

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Column(name = "caption", length = 2000)
  private String caption;

  @Column(name = "film_stock_id")
  private Long filmStockId;

  @Column(name = "film_stock_name_text", length = 100)
  private String filmStockNameText;

  @Column(name = "camera", length = 100)
  private String camera;

  @Column(name = "film_lab_id")
  private Long filmLabId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentStatus status = ContentStatus.VISIBLE;
}
