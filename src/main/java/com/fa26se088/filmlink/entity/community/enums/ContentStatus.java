package com.fa26se088.filmlink.entity.community.enums;

/**
 * Trạng thái nội dung có kiểm duyệt: {@code lab_reviews}, {@code photo_feed_posts}, {@code
 * photo_feed_comments} (cùng một bộ giá trị CHECK). Nội dung không bao giờ bị xoá vật lý (UC50,
 * CR-15) để quyết định kiểm duyệt còn hoàn tác được.
 */
public enum ContentStatus {
  /** Hiển thị công khai. */
  VISIBLE,
  /** Bị Moderator ẩn. */
  HIDDEN,
  /** Tác giả gỡ, hoặc bị Moderator gỡ. */
  REMOVED
}
