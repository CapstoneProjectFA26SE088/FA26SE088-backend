package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Đề xuất giá phản hồi (counter-offer) của người bán cho món đồ ký gửi (UC47). */
public record CounterPriceOfferRequest(
    @NotNull @Min(1) @Max(500_000_000L) Long priceVnd,
    @NotBlank @Size(min = 1, max = 500) String justification) {}
