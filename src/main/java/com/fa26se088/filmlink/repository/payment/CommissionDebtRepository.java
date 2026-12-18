package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.dto.payment.request.AdminCommissionDebtFilter;
import com.fa26se088.filmlink.entity.payment.CommissionDebt;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/** Repository cho {@link CommissionDebt}. */
@Repository
public interface CommissionDebtRepository
    extends JpaRepository<CommissionDebt, Long>, JpaSpecificationExecutor<CommissionDebt> {

  Optional<CommissionDebt> findByFilmLabIdAndBillingPeriod(Long filmLabId, LocalDate billingPeriod);

  boolean existsByFilmLabIdAndBillingPeriod(Long filmLabId, LocalDate billingPeriod);

  Page<CommissionDebt> findByFilmLabId(Long filmLabId, Pageable pageable);

  List<CommissionDebt> findByFilmLabIdAndStatusNot(Long filmLabId, CommissionDebtStatus status);

  List<CommissionDebt> findByFilmLabIdAndStatusNotAndDueDateBefore(
      Long filmLabId, CommissionDebtStatus status, LocalDate thresholdDate);

  List<CommissionDebt> findByStatusNotAndDueDateBefore(
      CommissionDebtStatus status, LocalDate thresholdDate);

  static Specification<CommissionDebt> byFilter(
      AdminCommissionDebtFilter filter, LocalDate todayVn) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      if (filter.status() != null) {
        predicates.add(cb.equal(root.get("status"), filter.status()));
      }
      if (Boolean.TRUE.equals(filter.overdueOnly())) {
        predicates.add(cb.notEqual(root.get("status"), CommissionDebtStatus.PAID));
        predicates.add(cb.lessThan(root.get("dueDate"), todayVn));
      } else if (Boolean.FALSE.equals(filter.overdueOnly())) {
        predicates.add(
            cb.or(
                cb.equal(root.get("status"), CommissionDebtStatus.PAID),
                cb.greaterThanOrEqualTo(root.get("dueDate"), todayVn)));
      }
      if (filter.billingPeriod() != null) {
        predicates.add(
            cb.equal(root.get("billingPeriod"), filter.billingPeriod().withDayOfMonth(1)));
      }
      if (filter.filmLabId() != null) {
        predicates.add(cb.equal(root.get("filmLabId"), filter.filmLabId()));
      }
      if (filter.hasPendingReport() != null && query != null) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<Payment> pRoot = sub.from(Payment.class);
        sub.select(pRoot.get("id"))
            .where(
                cb.equal(pRoot.get("commissionDebtId"), root.get("id")),
                cb.equal(pRoot.get("purpose"), PaymentPurpose.DEBT_PAYMENT),
                cb.equal(pRoot.get("status"), PaymentStatus.PENDING));
        if (Boolean.TRUE.equals(filter.hasPendingReport())) {
          predicates.add(cb.exists(sub));
        } else {
          predicates.add(cb.not(cb.exists(sub)));
        }
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
