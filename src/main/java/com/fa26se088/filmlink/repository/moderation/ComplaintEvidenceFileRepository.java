package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.moderation.ComplaintEvidenceFile;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository cho bảng append-only {@link ComplaintEvidenceFile} (UC51). */
public interface ComplaintEvidenceFileRepository
    extends JpaRepository<ComplaintEvidenceFile, Long> {

  List<ComplaintEvidenceFile> findByComplaintIdOrderByCreatedAtAscIdAsc(Long complaintId);

  long countByComplaintId(Long complaintId);
}
