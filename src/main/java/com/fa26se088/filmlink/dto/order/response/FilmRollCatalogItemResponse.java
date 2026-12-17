package com.fa26se088.filmlink.dto.order.response;

/** UC20, UC22 (N-05): khổ phim hoặc quy trình tráng của một cuộn, kể cả khi đã ngừng dùng. */
public record FilmRollCatalogItemResponse(Long id, String code, String displayName) {}
