package com.fa26se088.filmlink.repository.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ReferencePriceSnapshot} (append-only). */
@Repository
public interface ReferencePriceSnapshotRepository
    extends JpaRepository<ReferencePriceSnapshot, Long> {

  Optional<ReferencePriceSnapshot> findTopByConsignmentItemIdOrderByComputedAtDesc(
      Long consignmentItemId);

  List<ReferencePriceSnapshot> findByConsignmentItemIdOrderByComputedAtDesc(Long consignmentItemId);
}
