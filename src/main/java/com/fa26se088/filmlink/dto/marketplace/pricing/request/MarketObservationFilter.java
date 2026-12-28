package com.fa26se088.filmlink.dto.marketplace.pricing.request;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;

/** Bộ lọc tìm kiếm quan sát giá thị trường dành cho Admin. */
public record MarketObservationFilter(
    PriceObservationSource sourceType,
    PriceSpaceType priceSpace,
    ObservationEligibility eligibility,
    Boolean isNoise,
    Boolean isComboBundle,
    String brand,
    String normalizedModel) {}
