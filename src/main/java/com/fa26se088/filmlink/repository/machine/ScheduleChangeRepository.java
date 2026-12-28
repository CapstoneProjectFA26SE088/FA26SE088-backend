package com.fa26se088.filmlink.repository.machine;

import com.fa26se088.filmlink.entity.machine.ScheduleChange;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Truy vấn và quản lý lịch sử dời ngày hẹn trả đơn hàng do sự cố máy (UC71, UC72). */
public interface ScheduleChangeRepository extends JpaRepository<ScheduleChange, Long> {

  /** Lấy danh sách thay đổi lịch phát sinh từ một sự cố máy theo thứ tự ID tăng dần. */
  List<ScheduleChange> findByMachineIncidentIdOrderByIdAsc(Long machineIncidentId);

  /** Lấy danh sách thay đổi lịch phát sinh từ nhiều sự cố máy theo thứ tự ID tăng dần. */
  List<ScheduleChange> findByMachineIncidentIdInOrderByIdAsc(Collection<Long> machineIncidentIds);

  /** Tìm bản ghi thay đổi lịch theo ID và ID đơn hàng dịch vụ. */
  Optional<ScheduleChange> findByIdAndServiceOrderId(Long id, Long serviceOrderId);

  /** Lấy toàn bộ lịch sử thay đổi lịch của một đơn hàng, mới nhất trước (TC022, TC023). */
  List<ScheduleChange> findByServiceOrderIdOrderByIdDesc(Long serviceOrderId);

  /** Lấy lịch sử thay đổi lịch cho nhiều đơn hàng cùng lúc, mới nhất trước (tránh N+1). */
  List<ScheduleChange> findByServiceOrderIdInOrderByIdDesc(Collection<Long> serviceOrderIds);

  /**
   * BR-62, UH-53: ID các lượt đổi lịch cần khách trả lời, chưa có lựa chọn và đã quá {@code
   * response_due_at}, hạn sớm nhất trước.
   */
  @Query(
      "select c.id from ScheduleChange c where c.requiresResponse = true"
          + " and c.customerChoice is null and c.responseDueAt < :now"
          + " order by c.responseDueAt asc, c.id asc")
  List<Long> findOverdueUnansweredIds(@Param("now") Instant now, Pageable pageable);

  /**
   * BR-62: ghi {@code WAIT} cho lượt đổi lịch nếu nó <b>vẫn</b> quá hạn và chưa có lựa chọn. Điều
   * kiện nằm trong câu UPDATE nên khách vừa trả lời, hoặc job chạy lại, sẽ không bị ghi đè.
   *
   * @return 1 nếu đã ghi, 0 nếu bản ghi không còn thỏa điều kiện
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update ScheduleChange c set c.customerChoice ="
          + " com.fa26se088.filmlink.entity.machine.enums.ScheduleChangeChoice.WAIT,"
          + " c.respondedAt = :now, c.customerNote = null, c.updatedAt = :now"
          + " where c.id = :id and c.requiresResponse = true and c.customerChoice is null"
          + " and c.responseDueAt < :now")
  int markAutoWaitIfStillOverdue(@Param("id") Long id, @Param("now") Instant now);

  /** UC72: số lần đổi lịch của một đơn hàng. */
  long countByServiceOrderId(Long serviceOrderId);
}
