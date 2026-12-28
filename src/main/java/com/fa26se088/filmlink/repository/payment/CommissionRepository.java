package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.dto.payment.request.AdminCommissionFilter;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link Commission}. */
@Repository
public interface CommissionRepository
    extends JpaRepository<Commission, Long>, JpaSpecificationExecutor<Commission> {

  static Specification<Commission> byFilter(AdminCommissionFilter filter) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      if (filter.kind() != null) {
        predicates.add(cb.equal(root.get("kind"), filter.kind()));
      }
      if (filter.collectionMode() != null) {
        predicates.add(cb.equal(root.get("collectionMode"), filter.collectionMode()));
      }
      if (filter.status() != null) {
        predicates.add(cb.equal(root.get("status"), filter.status()));
      }
      if (filter.filmLabId() != null) {
        predicates.add(cb.equal(root.get("filmLabId"), filter.filmLabId()));
      }
      if (filter.commissionDebtId() != null) {
        predicates.add(cb.equal(root.get("commissionDebtId"), filter.commissionDebtId()));
      }
      if (filter.from() != null) {
        predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from()));
      }
      if (filter.to() != null) {
        predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), filter.to()));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  Optional<Commission> findByServiceOrderIdAndKind(Long serviceOrderId, CommissionKind kind);

  Optional<Commission> findByConsignmentSaleIdAndKind(Long consignmentSaleId, CommissionKind kind);

  List<Commission> findByServiceOrderIdInAndKind(
      Collection<Long> serviceOrderIds, CommissionKind kind);

  List<Commission> findByCommissionDebtIdOrderByIdAsc(Long commissionDebtId);

  boolean existsByServiceOrderIdAndKind(Long serviceOrderId, CommissionKind kind);

  boolean existsByConsignmentSaleIdAndKind(Long consignmentSaleId, CommissionKind kind);

  boolean existsByComplaintIdAndKind(Long complaintId, CommissionKind kind);

  boolean existsByConsignmentReturnRequestIdAndKind(
      Long consignmentReturnRequestId, CommissionKind kind);

  Page<Commission> findByFilmLabId(Long filmLabId, Pageable pageable);

  List<Commission> findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
      Long filmLabId,
      CommissionCollectionMode collectionMode,
      List<CommissionStatus> statuses,
      Instant threshold);

  /** Hoa hồng đơn đã khấu trừ, đủ điều kiện chi trả và chưa có dòng trong payout_items. */
  @Query(
      "SELECT c FROM Commission c WHERE c.kind = :kind AND c.collectionMode = :mode"
          + " AND c.status = :status AND c.eligibleAt <= :now AND c.serviceOrderId IS NOT NULL"
          + " AND NOT EXISTS (SELECT 1 FROM PayoutItem pi WHERE pi.serviceOrderId = c.serviceOrderId)"
          + " ORDER BY c.filmLabId, c.id")
  List<Commission> findPayable(
      @Param("kind") CommissionKind kind,
      @Param("mode") CommissionCollectionMode mode,
      @Param("status") CommissionStatus status,
      @Param("now") Instant now);

  @Query(
      "SELECT DISTINCT c.filmLabId FROM Commission c"
          + " WHERE c.collectionMode = :mode AND c.status IN :statuses AND c.eligibleAt < :threshold")
  List<Long> findDistinctLabIdsWithUnbilledCommissions(
      @Param("mode") CommissionCollectionMode mode,
      @Param("statuses") List<CommissionStatus> statuses,
      @Param("threshold") Instant threshold);
}
