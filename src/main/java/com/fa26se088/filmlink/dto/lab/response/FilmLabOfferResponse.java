package com.fa26se088.filmlink.dto.lab.response;

/**
 * Một cặp (khổ phim, quy trình) lab đang bán (UC17 so sánh, UC18 gợi ý), gom từ các gói {@code
 * ON_SALE} có master data còn ACTIVE (BR-16).
 *
 * @param minPriceVnd giá thấp nhất trong các gói của cặp này
 * @param minTurnaroundDays thời gian trả Standard ngắn nhất (ngày) trong các gói của cặp này
 */
public record FilmLabOfferResponse(
    CatalogRefResponse filmFormat,
    CatalogRefResponse filmProcess,
    Long minPriceVnd,
    Short minTurnaroundDays) {}
