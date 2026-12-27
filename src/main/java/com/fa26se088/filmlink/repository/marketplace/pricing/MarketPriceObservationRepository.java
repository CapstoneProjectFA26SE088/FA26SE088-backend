package com.fa26se088.filmlink.repository.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

/** Repository cho {@link MarketPriceObservation} (Layer 1 &amp; Layer 2). */
@Repository
public interface MarketPriceObservationRepository
    extends JpaRepository<MarketPriceObservation, Long>,
        JpaSpecificationExecutor<MarketPriceObservation> {

  boolean existsByConsignmentSaleId(Long consignmentSaleId);

  Optional<MarketPriceObservation> findByConsignmentSaleId(Long consignmentSaleId);

  boolean existsBySourceTypeAndExternalRef(PriceObservationSource sourceType, String externalRef);

  /**
   * Nạp toàn bộ quan sát hợp lệ theo loại thiết bị, không gian giá, tập trạng thái eligibility và
   * cờ combo (đã loại {@code isNoise = true}).
   */
  List<MarketPriceObservation>
      findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
          ConsignmentItemType assetType,
          PriceSpaceType priceSpace,
          Collection<ObservationEligibility> eligibilities,
          boolean comboBundle);
}
