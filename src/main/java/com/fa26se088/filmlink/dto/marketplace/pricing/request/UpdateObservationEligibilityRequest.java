package com.fa26se088.filmlink.dto.marketplace.pricing.request;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Yêu cầu Admin cập nhật trạng thái eligibility cho một quan sát giá thị trường. */
public record UpdateObservationEligibilityRequest(
    @NotNull ObservationEligibility eligibility, @Size(max = 500) String reason) {}
