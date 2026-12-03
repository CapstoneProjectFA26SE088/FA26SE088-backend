package com.fa26se088.filmlink.dto.order.response;

/**
 * UC20, BR-63: một dòng in trong báo giá. {@code unitPriceVnd} là bậc có {@code minQuantity} lớn
 * nhất ≤ {@code quantity}; {@code amountVnd = quantity × unitPriceVnd}.
 *
 * @param rollSequence cuộn thứ mấy trong request; {@code null} = in cho cả đơn
 */
public record PrintLineQuoteResponse(
    Long printSizeId,
    String code,
    String displayName,
    short quantity,
    Short rollSequence,
    long unitPriceVnd,
    long amountVnd) {}
