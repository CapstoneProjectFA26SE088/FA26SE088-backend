package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.dto.payment.request.AdminPayoutFilter;
import com.fa26se088.filmlink.entity.payment.Payout;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link Payout}. */
@Repository
public interface PayoutRepository
    extends JpaRepository<Payout, Long>, JpaSpecificationExecutor<Payout> {

  Optional<Payout> findByPayoutCode(String payoutCode);

  Page<Payout> findByFilmLabId(Long filmLabId, Pageable pageable);

  Page<Payout> findByRecipientAccountId(Long recipientAccountId, Pageable pageable);

  Page<Payout> findByStatus(PayoutStatus status, Pageable pageable);

  /** Khoá dòng payout để hai Admin không cùng thao tác trên một đợt chi trả. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Payout p WHERE p.id = :id")
  Optional<Payout> findByIdForUpdate(@Param("id") Long id);

  static Specification<Payout> byFilter(AdminPayoutFilter filter) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      if (filter.status() != null) {
        predicates.add(cb.equal(root.get("status"), filter.status()));
      }
      if (filter.recipientType() != null) {
        predicates.add(cb.equal(root.get("recipientType"), filter.recipientType()));
      }
      if (filter.filmLabId() != null) {
        predicates.add(cb.equal(root.get("filmLabId"), filter.filmLabId()));
      }
      if (filter.payoutCode() != null && !filter.payoutCode().isBlank()) {
        String pattern = "%" + filter.payoutCode().trim().toUpperCase(Locale.ROOT) + "%";
        predicates.add(cb.like(cb.upper(root.get("payoutCode")), pattern));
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
}
