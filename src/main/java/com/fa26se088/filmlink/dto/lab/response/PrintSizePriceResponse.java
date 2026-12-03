package com.fa26se088.filmlink.dto.lab.response;

import java.util.List;

/** Giá in của một khổ (UC13, BR-63); {@code tiers} sắp theo {@code minQuantity} tăng dần. */
public record PrintSizePriceResponse(
    Long printSizeId, String code, String displayName, List<PrintPriceTierResponse> tiers) {}
