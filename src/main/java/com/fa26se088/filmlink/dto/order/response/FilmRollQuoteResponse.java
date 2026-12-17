package com.fa26se088.filmlink.dto.order.response;

/**
 * Giá của một cuộn trong báo giá (Report 4 §3.5): {@code rollPriceVnd = unitPriceVnd +
 * scanOptionPriceVnd + pushPullSurchargeVnd}.
 *
 * @param rollSequence thứ tự cuộn trong đơn, bắt đầu từ 1
 * @param film UC20 (N-05): thông tin cuộn phim kèm cảnh báo; {@code CROSS_PROCESS} thì phải gửi
 *     {@code crossProcessConfirmed: true} khi tạo đơn, {@code INCOMPATIBLE_PROCESS} thì phải đổi gói
 */
public record FilmRollQuoteResponse(
    int rollSequence,
    Long servicePackageId,
    String packageName,
    Long servicePackageScanOptionId,
    String scanResolutionLabel,
    short pushPullStops,
    long unitPriceVnd,
    long scanOptionPriceVnd,
    long pushPullSurchargeVnd,
    long rollPriceVnd,
    FilmRollContextResponse film) {}
