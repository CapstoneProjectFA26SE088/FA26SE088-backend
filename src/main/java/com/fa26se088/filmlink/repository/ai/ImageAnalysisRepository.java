package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImageAnalysisRepository extends JpaRepository<ImageAnalysis, Long> {

  /** UC40: phân tích của các preview trong một cuộn ({@code uq_image_analyses_scan}). */
  List<ImageAnalysis> findByScanFileIdIn(Collection<Long> scanFileIds);

  /**
   * UH-08: hàng đợi thử lại, cũ nhất trước (index một phần {@code ix_image_analyses_pending}).
   * Lấy dòng {@code RETRYING} và dòng {@code PENDING} đã nằm quá {@code stalePendingBefore} (bị bỏ
   * dở do app khởi động lại).
   */
  @Query(
      "select a.id from ImageAnalysis a where a.status = :retrying"
          + " or (a.status = :pending and a.updatedAt < :stalePendingBefore)"
          + " order by a.updatedAt asc, a.id asc")
  List<Long> findRetryQueue(
      @Param("retrying") ImageAnalysisStatus retrying,
      @Param("pending") ImageAnalysisStatus pending,
      @Param("stalePendingBefore") Instant stalePendingBefore,
      Pageable pageable);
}
