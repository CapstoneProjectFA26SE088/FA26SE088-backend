package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContentReportRepository extends JpaRepository<ContentReport, Long> {

  boolean existsByReporterAccountIdAndTargetTypeAndTargetId(
      Long reporterAccountId, ModeratableContentType targetType, Long targetId);

  long countByReporterAccountIdAndCreatedAtGreaterThanEqual(Long reporterAccountId, Instant from);

  /** Báo cáo của một người, mới nhất trước; {@code status} null = mọi trạng thái. */
  @Query(
      """
      select r from ContentReport r
      where r.reporterAccountId = :accountId and (:status is null or r.status = :status)
      order by r.createdAt desc, r.id desc
      """)
  Page<ContentReport> findByReporter(
      @Param("accountId") Long accountId,
      @Param("status") ContentReportStatus status,
      Pageable pageable);

  @Query(
      """
      select r from ContentReport r
      where r.targetType = :targetType and r.targetId = :targetId and r.status = :status
      order by r.createdAt, r.id
      """)
  List<ContentReport> findByTarget(
      @Param("targetType") ModeratableContentType targetType,
      @Param("targetId") Long targetId,
      @Param("status") ContentReportStatus status);

  /**
   * Khoá báo cáo của một nội dung. Cùng khoá theo thứ tự {@code id} với {@link
   * #findByReporterForUpdate} để quyết định và bác hàng loạt không deadlock.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select r from ContentReport r
      where r.targetType = :targetType and r.targetId = :targetId and r.status = :status
      order by r.id
      """)
  List<ContentReport> findByTargetForUpdate(
      @Param("targetType") ModeratableContentType targetType,
      @Param("targetId") Long targetId,
      @Param("status") ContentReportStatus status);

  /** UH-29: khoá báo cáo của một người gửi trong khoảng thời gian, tính cả hai đầu. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select r from ContentReport r
      where r.reporterAccountId = :accountId and r.status = :status
        and r.createdAt between :from and :to
      order by r.id
      """)
  List<ContentReport> findByReporterForUpdate(
      @Param("accountId") Long accountId,
      @Param("status") ContentReportStatus status,
      @Param("from") Instant from,
      @Param("to") Instant to);

  /** Số báo cáo mỗi quyết định đã xử lý; quyết định không xử lý báo cáo nào thì không có dòng. */
  @Query(
      """
      select r.moderationActionId as actionId, count(r) as total from ContentReport r
      where r.moderationActionId in :actionIds
      group by r.moderationActionId
      """)
  List<ActionReportCount> countByActions(@Param("actionIds") Collection<Long> actionIds);

  /** Một dòng của {@link #countByActions}. */
  interface ActionReportCount {
    Long getActionId();

    Long getTotal();
  }
}
