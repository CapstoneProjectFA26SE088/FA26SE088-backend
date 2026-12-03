package com.fa26se088.filmlink.dto.lab.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Một bậc giá in (UC13, BR-63).
 *
 * @param minQuantity số tấm tối thiểu để áp đơn giá này, 1..500 ({@code order_print_lines.quantity}
 *     tối đa 500)
 * @param unitPriceVnd đơn giá một tấm, 1..50.000.000 ({@code ck_print_price_tiers_price})
 */
public record PrintPriceTierRequest(
    @NotNull @Min(1) @Max(500) Short minQuantity,
    @NotNull @Min(1) @Max(50_000_000) Long unitPriceVnd) {}
