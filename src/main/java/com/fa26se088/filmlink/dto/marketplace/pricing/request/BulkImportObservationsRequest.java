package com.fa26se088.filmlink.dto.marketplace.pricing.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Yêu cầu Admin nhập hàng loạt quan sát giá thị trường bên ngoài (tối đa 1000 bản ghi/lần). */
public record BulkImportObservationsRequest(
    @NotEmpty @Size(max = 1000) List<@Valid ImportMarketObservationItemRequest> observations) {}
