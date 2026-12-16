package com.fa26se088.filmlink.entity.moderation.enums;

/** Trạng thái Content Report ({@code ck_content_reports_status}). */
public enum ContentReportStatus {
  OPEN,
  /** Nội dung được giữ, hoặc báo cáo bị bác hàng loạt (UH-29). */
  DISMISSED,
  /** Nội dung đã bị ẩn hoặc gỡ. */
  ACTIONED
}
