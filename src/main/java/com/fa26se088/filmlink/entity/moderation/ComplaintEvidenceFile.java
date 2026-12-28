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
 * Tệp bằng chứng đính kèm khiếu nại (UC51), bảng append-only {@code complaint_evidence_files}
 * (không kế thừa {@code BaseEntity}).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "complaint_evidence_files")
public class ComplaintEvidenceFile {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "complaint_id", nullable = false)
  private Long complaintId;

  @Column(name = "uploaded_by_account_id", nullable = false)
  private Long uploadedByAccountId;

  @Column(name = "file_name", nullable = false, length = 255)
  private String fileName;

  @Column(name = "blob_key", nullable = false, length = 500)
  private String blobKey;

  @Column(name = "content_type", nullable = false, length = 100)
  private String contentType;

  @Column(name = "size_bytes", nullable = false)
  private Long sizeBytes;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
