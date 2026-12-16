package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Ảnh của bài Photo Feed (UC39), bảng {@code photo_feed_post_images}, 1–10 ảnh mỗi bài. Ảnh không
 * đổi sau khi đăng.
 */
@Getter
@Setter
@Entity
@Table(name = "photo_feed_post_images")
public class PhotoFeedPostImage extends BaseEntity {

  @Column(name = "photo_feed_post_id", nullable = false)
  private Long photoFeedPostId;

  @Column(name = "blob_key", nullable = false, length = 500)
  private String blobKey;

  @Column(name = "display_order", nullable = false)
  private Short displayOrder;
}
