package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentReturnRequest;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentReturnRequest} (UC66). */
@Repository
public interface ConsignmentReturnRequestRepository
    extends JpaRepository<ConsignmentReturnRequest, Long> {

  boolean existsByConsignmentSaleId(Long consignmentSaleId);

  boolean existsByConsignmentSaleIdAndStatusIn(
      Long consignmentSaleId, Collection<ConsignmentReturnRequestStatus> statuses);

  Optional<ConsignmentReturnRequest> findByConsignmentSaleId(Long consignmentSaleId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM ConsignmentReturnRequest r WHERE r.id = :id")
  Optional<ConsignmentReturnRequest> findByIdForUpdate(@Param("id") Long id);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM ConsignmentReturnRequest r WHERE r.consignmentSaleId = :saleId")
  Optional<ConsignmentReturnRequest> findByConsignmentSaleIdForUpdate(
      @Param("saleId") Long saleId);

  @Query(
      value =
          """
          SELECT r FROM ConsignmentReturnRequest r
          JOIN ConsignmentSale s ON s.id = r.consignmentSaleId
          WHERE s.filmLabId = :filmLabId
            AND (:status IS NULL OR r.status = :status)
          ORDER BY r.createdAt DESC, r.id DESC
          """,
      countQuery =
          """
          SELECT COUNT(r) FROM ConsignmentReturnRequest r
          JOIN ConsignmentSale s ON s.id = r.consignmentSaleId
          WHERE s.filmLabId = :filmLabId
            AND (:status IS NULL OR r.status = :status)
          """)
  Page<ConsignmentReturnRequest> findByFilmLabIdAndOptionalStatus(
      @Param("filmLabId") Long filmLabId,
      @Param("status") ConsignmentReturnRequestStatus status,
      Pageable pageable);
}
