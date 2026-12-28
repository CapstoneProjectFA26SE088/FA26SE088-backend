package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.moderation.ComplaintStatement;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository cho bảng append-only {@link ComplaintStatement} (UC51, UC52). */
public interface ComplaintStatementRepository extends JpaRepository<ComplaintStatement, Long> {

  List<ComplaintStatement> findByComplaintIdOrderByCreatedAtAscIdAsc(Long complaintId);
}
