package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentPriceAgreement} (append-only, UC47, BR-52). */
@Repository
public interface ConsignmentPriceAgreementRepository
    extends JpaRepository<ConsignmentPriceAgreement, Long> {

  Optional<ConsignmentPriceAgreement> findTopByConsignmentItemIdOrderByVersionNumberDesc(
      Long consignmentItemId);

  List<ConsignmentPriceAgreement> findByConsignmentItemIdOrderByVersionNumberAsc(
      Long consignmentItemId);
}
