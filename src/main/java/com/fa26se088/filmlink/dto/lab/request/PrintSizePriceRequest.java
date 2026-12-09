package com.fa26se088.filmlink.dto.lab.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Giá in của một khổ (UC13, BR-63). Service kiểm thêm: khổ ACTIVE, có bậc {@code minQuantity = 1},
 * {@code minQuantity} không trùng trong khổ.
 */
public record PrintSizePriceRequest(
    @NotNull Long printSizeId,
    @NotNull @Size(max = 20) List<@NotNull @Valid PrintPriceTierRequest> tiers) {}
