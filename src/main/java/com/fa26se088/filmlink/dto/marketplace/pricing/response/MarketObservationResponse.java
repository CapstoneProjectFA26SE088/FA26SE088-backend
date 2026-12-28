package com.fa26se088.filmlink.dto.marketplace.pricing.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.time.Instant;

/** DTO phản hồi chi tiết một bản ghi quan sát giá thị trường. */
public record MarketObservationResponse(
    Long id,
    PriceSpaceType priceSpace,
    PriceObservationSource sourceType,
    String externalRef,
    Long consignmentSaleId,
    ConsignmentItemType assetType,
    String brand,
    String rawModel,
    String normalizedModel,
    String variant,
    String lensMount,
    ConditionGrade conditionGrade,
    FunctionalStatus functionalStatus,
    Boolean hasOpticalDefect,
    boolean isComboBundle,
    boolean isNoise,
    ObservationEligibility eligibility,
    Long observedPriceVnd,
    String district,
    String sellerHash,
    Instant observedAt,
    Instant createdAt,
    Instant updatedAt) {}
