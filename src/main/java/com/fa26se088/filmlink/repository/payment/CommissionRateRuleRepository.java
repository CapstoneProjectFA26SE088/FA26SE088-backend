package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.entity.payment.CommissionRateRule;
import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/** Repository cho {@link CommissionRateRule}. */
@Repository
public interface CommissionRateRuleRepository
    extends JpaRepository<CommissionRateRule, Long>,
        JpaSpecificationExecutor<CommissionRateRule> {

  List<CommissionRateRule> findByServicePackageIdIn(Collection<Long> servicePackageIds);

  Optional<CommissionRateRule> findByFilmLabId(Long filmLabId);

  Optional<CommissionRateRule> findByServicePackageId(Long servicePackageId);

  boolean existsByFilmLabId(Long filmLabId);

  boolean existsByServicePackageId(Long servicePackageId);

  static Specification<CommissionRateRule> byFilter(
      CommissionRateRuleTargetType targetType, Long filmLabId, Long servicePackageId) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (targetType == CommissionRateRuleTargetType.LAB) {
        predicates.add(cb.isNotNull(root.get("filmLabId")));
      } else if (targetType == CommissionRateRuleTargetType.PACKAGE) {
        predicates.add(cb.isNotNull(root.get("servicePackageId")));
      }
      if (filmLabId != null) {
        predicates.add(cb.equal(root.get("filmLabId"), filmLabId));
      }
      if (servicePackageId != null) {
        predicates.add(cb.equal(root.get("servicePackageId"), servicePackageId));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
