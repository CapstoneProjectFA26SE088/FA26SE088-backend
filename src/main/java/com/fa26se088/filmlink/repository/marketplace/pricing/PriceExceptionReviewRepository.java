package com.fa26se088.filmlink.repository.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/** Repository cho {@link PriceExceptionReview}. */
@Repository
public interface PriceExceptionReviewRepository
    extends JpaRepository<PriceExceptionReview, Long>,
        JpaSpecificationExecutor<PriceExceptionReview> {

  List<PriceExceptionReview> findByReferenceSnapshotId(Long referenceSnapshotId);

  List<PriceExceptionReview> findByStatusOrderByCreatedAtDesc(PriceExceptionReviewStatus status);

  boolean existsByReferenceSnapshotIdAndTriggerRuleCode(
      Long referenceSnapshotId, String triggerRuleCode);
}
