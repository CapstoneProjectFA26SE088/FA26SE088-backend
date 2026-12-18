package com.fa26se088.filmlink.dto.order.response;

/**
 * UC20, UC22 (N-05): dòng phim trong danh mục của một cuộn.
 *
 * @param nominalIso ISO danh định trong danh mục
 */
public record FilmRollStockResponse(Long id, String manufacturer, String name, Short nominalIso) {}
