package com.fa26se088.filmlink.entity.community;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/**
 * Lab Review (ERD #40; UC37, UC38, BR-33), bảng {@code lab_reviews}. Mỗi Service Order tối đa một
 * đánh giá ({@code uq_lab_reviews_order}). {@link #filmLabId} là bản sao của {@code
 * service_orders.film_lab_id}.
 */
@Getter
@Setter
@Entity
@Table(name = "lab_reviews")
public class LabReview extends BaseEntity {

  @Column(name = "service_order_id", nullable = false)
  private Long serviceOrderId;

  @Column(name = "film_lab_id", nullable = false)
  private Long filmLabId;

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  /** 1–5 sao. */
  @Column(name = "rating", nullable = false)
  private Short rating;

  @Column(name = "content", nullable = false, length = 2000)
  private String content;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContentStatus status = ContentStatus.VISIBLE;

  /**
   * UC38: câu trả lời của lab; luôn đi cùng {@link #labRepliedAt} ({@code ck_lab_reviews_reply}).
   */
  @Column(name = "lab_reply", length = 2000)
  private String labReply;

  @Column(name = "lab_replied_at")
  private Instant labRepliedAt;
}
