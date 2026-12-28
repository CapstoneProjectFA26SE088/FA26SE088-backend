package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.moderation.Complaint;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository cho {@link Complaint} (UC51, UC52). */
public interface ComplaintRepository extends JpaRepository<Complaint, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT c FROM Complaint c WHERE c.id = :id")
  Optional<Complaint> findByIdForUpdate(@Param("id") Long id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      SELECT c FROM Complaint c
      WHERE c.serviceOrderId = :serviceOrderId
        AND c.complaintType = :complaintType
        AND c.status <> com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus.RESOLVED
      """)
  Optional<Complaint> findOpenByServiceOrderAndTypeForUpdate(
      @Param("serviceOrderId") Long serviceOrderId,
      @Param("complaintType") ComplaintType complaintType);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      SELECT c FROM Complaint c
      WHERE c.consignmentSaleId = :consignmentSaleId
        AND c.complaintType = :complaintType
        AND c.status <> com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus.RESOLVED
      """)
  Optional<Complaint> findOpenByConsignmentSaleAndTypeForUpdate(
      @Param("consignmentSaleId") Long consignmentSaleId,
      @Param("complaintType") ComplaintType complaintType);

  @Query(
      """
      SELECT c.id FROM Complaint c
      WHERE c.status = com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus.AWAITING_INFORMATION
        AND c.informationDueAt < :now
      ORDER BY c.id ASC
      """)
  List<Long> findExpiredAwaitingInformationIds(@Param("now") Instant now);
}
