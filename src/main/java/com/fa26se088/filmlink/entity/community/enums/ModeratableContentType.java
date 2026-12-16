package com.fa26se088.filmlink.entity.community.enums;

/**
 * Loại nội dung báo cáo và kiểm duyệt được (UC49, UC50), khớp {@code ck_content_reports_target}.
 *
 * <p>Loại nào dùng được ở đợt hiện tại do các bean {@code ModeratableContentService} quyết định;
 * chưa có bean thì API trả 400 {@code REPORT_TARGET_NOT_SUPPORTED}.
 */
public enum ModeratableContentType {
  PHOTO_FEED_POST,
  PHOTO_FEED_COMMENT,
  LAB_REVIEW,
  FORUM_THREAD,
  FORUM_ANSWER,
  CONSIGNMENT_LISTING
}
