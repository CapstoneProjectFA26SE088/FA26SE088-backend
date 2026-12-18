package com.fa26se088.filmlink.repository.payment;

import com.fa26se088.filmlink.entity.payment.LabSanction;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/** Repository cho {@link LabSanction}. */
@Repository
public interface LabSanctionRepository
    extends JpaRepository<LabSanction, Long>, JpaSpecificationExecutor<LabSanction> {

  Optional<LabSanction> findByFilmLabIdAndLiftedAtIsNull(Long filmLabId);

  List<LabSanction> findByFilmLabIdInAndLiftedAtIsNull(Collection<Long> filmLabIds);

  long countByLiftedAtIsNull();

  static Specification<LabSanction> byFilter(
      Boolean activeOnly, Short sanctionLevel, Long filmLabId) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (Boolean.TRUE.equals(activeOnly)) {
        predicates.add(cb.isNull(root.get("liftedAt")));
      }
      if (sanctionLevel != null) {
        predicates.add(cb.equal(root.get("sanctionLevel"), sanctionLevel));
      }
      if (filmLabId != null) {
        predicates.add(cb.equal(root.get("filmLabId"), filmLabId));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
