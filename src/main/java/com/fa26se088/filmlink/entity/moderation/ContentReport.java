package com.fa26se088.filmlink.entity.moderation;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Content Report (ERD #48, UC49), bảng {@code content_reports}. Nội dung được xác định bằng cặp
 * {@link #targetType}, {@link #targetId}, không có FK.
 */
@Getter
@Entity
@Table(name = "content_reports")
public class ContentReport extends BaseEntity {

  @Setter
  @Column(name = "reporter_account_id", nullable = false, updatable = false)
  private Long reporterAccountId;

  @Setter
  @Enumerated(EnumType.STRING)
  @Column(name = "target_type", nullable = false, length = 30, updatable = false)
  private ModeratableContentType targetType;

  @Setter
  @Column(name = "target_id", nullable = false, updatable = false)
  private Long targetId;

  @Setter
  @Enumerated(EnumType.STRING)
  @Column(name = "violation_type", nullable = false, length = 30, updatable = false)
  private ViolationType violationType;

  @Setter
  @Column(name = "description", length = 500, updatable = false)
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentReportStatus status = ContentReportStatus.OPEN;

  /** Quyết định đã xử lý báo cáo; null khi còn OPEN hoặc bị bác hàng loạt. */
  @Column(name = "moderation_action_id")
  private Long moderationActionId;

  @Column(name = "handled_by_account_id")
  private Long handledByAccountId;

  @Column(name = "handled_at")
  private Instant handledAt;

  /** UC50: đóng báo cáo; {@code moderationActionId} null khi bác hàng loạt (UH-29). */
  public void handle(
      ContentReportStatus result, Long moderationActionId, Long moderatorId, Instant now) {
    this.status = result;
    this.moderationActionId = moderationActionId;
    this.handledByAccountId = moderatorId;
    this.handledAt = now;
  }
}
