package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Expert Article (ERD #45), bảng {@code expert_articles} (UC42–UC44, BR-12, BR-29).
 *
 * <p>Hai trạng thái độc lập: {@link #status} (hiển thị công khai) và {@link #kbStatus} (vào
 * Knowledge Base sau khi Moderator duyệt).
 *
 * <p>Các cột {@code kb_*} ràng buộc nhau ({@code ck_expert_articles_kb_submitted}, {@code
 * ck_expert_articles_kb_review}), nên chỉ đổi qua {@link #submitToKnowledgeBase}, {@link
 * #reviewForKnowledgeBase}. Tác giả và người duyệt là id thuần, không {@code @ManyToOne}.
 */
@Getter
@Entity
@Table(name = "expert_articles")
public class ExpertArticle extends BaseEntity {

  @Setter
  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Setter
  @Column(name = "title", nullable = false, length = 200)
  private String title;

  @Setter
  @Enumerated(EnumType.STRING)
  @Column(name = "category", nullable = false, length = 20)
  private ExpertArticleCategory category;

  @Setter
  @Column(name = "content", nullable = false, columnDefinition = "text")
  private String content;

  @Setter
  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ExpertArticleStatus status = ExpertArticleStatus.PUBLISHED;

  @Enumerated(EnumType.STRING)
  @Column(name = "kb_status", nullable = false, length = 20)
  private ExpertArticleKbStatus kbStatus = ExpertArticleKbStatus.NOT_SUBMITTED;

  @Column(name = "kb_submitted_at")
  private Instant kbSubmittedAt;

  @Column(name = "kb_reviewed_by_account_id")
  private Long kbReviewedByAccountId;

  @Column(name = "kb_reviewed_at")
  private Instant kbReviewedAt;

  @Column(name = "kb_rejection_reason", length = 500)
  private String kbRejectionReason;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version;

  /** Chờ Moderator duyệt: lần đề xuất mới, xoá kết quả duyệt cũ. */
  public void submitToKnowledgeBase(Instant now) {
    kbStatus = ExpertArticleKbStatus.PENDING_REVIEW;
    kbSubmittedAt = now;
    kbReviewedByAccountId = null;
    kbReviewedAt = null;
    kbRejectionReason = null;
  }

  /**
   * Kết quả duyệt: {@code APPROVED}, {@code REJECTED} hoặc {@code WITHDRAWN}.
   *
   * @param rejectionReason bắt buộc khi {@code REJECTED}, null với kết quả khác
   */
  public void reviewForKnowledgeBase(
      ExpertArticleKbStatus result, Long reviewerAccountId, Instant now, String rejectionReason) {
    kbStatus = result;
    kbReviewedByAccountId = reviewerAccountId;
    kbReviewedAt = now;
    kbRejectionReason = rejectionReason;
  }
}
