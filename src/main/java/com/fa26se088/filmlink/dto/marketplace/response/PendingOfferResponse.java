package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferParty;
import java.time.Instant;

/** Đề xuất giá đang chờ phản hồi của một thiết bị ký gửi. */
public record PendingOfferResponse(
    Long id,
    Short roundNumber,
    PriceOfferParty offeredByParty,
    Long priceVnd,
    String justification,
    Instant responseDueAt) {}
