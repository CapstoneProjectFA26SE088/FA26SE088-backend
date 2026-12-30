package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.ScanQualityAssessment;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** UC57: kết quả chấm chất lượng Preview Scan. */
public interface ScanQualityAssessmentRepository
    extends JpaRepository<ScanQualityAssessment, Long> {

  List<ScanQualityAssessment> findByScanFileIdIn(Collection<Long> scanFileIds);

  boolean existsByScanFileId(Long scanFileId);

  Optional<ScanQualityAssessment> findByScanFileId(Long scanFileId);

  /** Số ảnh đã gọi LLM xác nhận từ {@code from} (đầu ngày theo giờ Việt Nam). */
  long countByLlmVerifiedAtGreaterThanEqual(Instant from);
}
