package com.fa26se088.filmlink.entity.moderation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Giải trình bổ sung của các bên trong khiếu nại (UC51, UC52), bảng append-only {@code
 * complaint_statements} (không kế thừa {@code BaseEntity}).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "complaint_statements")
public class ComplaintStatement {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "complaint_id", nullable = false)
  private Long complaintId;

  @Column(name = "author_account_id", nullable = false)
  private Long authorAccountId;

  @Column(name = "content", nullable = false, length = 2000)
  private String content;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
