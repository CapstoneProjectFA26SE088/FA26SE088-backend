package com.fa26se088.filmlink.dto.marketplace.pricing.request;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Một bản ghi quan sát giá thị trường bên ngoài dùng cho nhập hàng loạt (Layer 1, Algo 1). */
public record ImportMarketObservationItemRequest(
    @NotNull PriceObservationSource sourceType,
    @NotNull PriceSpaceType priceSpace,
    @Size(max = 120) String externalRef,
    @NotNull ConsignmentItemType assetType,
    @Size(max = 60) String brand,
    @NotBlank @Size(max = 150) String rawModel,
    @Size(max = 60) String variant,
    @Size(max = 40) String lensMount,
    ConditionGrade conditionGrade,
    FunctionalStatus functionalStatus,
    Boolean hasOpticalDefect,
    Boolean isComboBundle,
    ObservationEligibility eligibility,
    @NotNull @Min(1) Long observedPriceVnd,
    @Size(max = 100) String district,
    @Size(max = 64) String sellerHash,
    Instant observedAt) {}
