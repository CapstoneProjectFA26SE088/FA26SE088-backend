package com.fa26se088.filmlink.repository.archive;

import com.fa26se088.filmlink.entity.archive.ScanCopyDeletion;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScanCopyDeletionRepository extends JpaRepository<ScanCopyDeletion, Long> {

  /**
   * UC75: tạo nghĩa vụ xoá cho một đơn; đơn đã có thì bỏ qua ({@code
   * uq_scan_copy_deletions_order}), kể cả khi hai instance cùng chạy job.
   *
   * @return 1 nếu tạo mới, 0 nếu đã có
   */
  @Modifying
  @Query(
      value =
          "INSERT INTO scan_copy_deletions (service_order_id, film_lab_id, due_at)"
              + " VALUES (:serviceOrderId, :filmLabId, :dueAt)"
              + " ON CONFLICT (service_order_id) DO NOTHING",
      nativeQuery = true)
  int insertIfAbsent(
      @Param("serviceOrderId") Long serviceOrderId,
      @Param("filmLabId") Long filmLabId,
      @Param("dueAt") Instant dueAt);

  /** UC75: khoá dòng trước khi nhắc. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select d from ScanCopyDeletion d where d.id = :id")
  Optional<ScanCopyDeletion> findByIdForUpdate(@Param("id") Long id);

  /** UC75: khoá nghĩa vụ xoá của các đơn thuộc lab trước khi xác nhận; {@code id} tăng dần. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select d from ScanCopyDeletion d where d.filmLabId = :filmLabId"
          + " and d.serviceOrderId in :serviceOrderIds order by d.id")
  List<ScanCopyDeletion> findByLabAndOrdersForUpdate(
      @Param("filmLabId") Long filmLabId,
      @Param("serviceOrderIds") Collection<Long> serviceOrderIds);
}
