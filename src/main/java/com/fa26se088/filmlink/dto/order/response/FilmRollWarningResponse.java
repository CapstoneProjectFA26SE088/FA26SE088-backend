package com.fa26se088.filmlink.dto.order.response;

/** UC20, UC22 (N-05): một cảnh báo của cuộn phim, chỉ để hiển thị, không chặn. */
public record FilmRollWarningResponse(FilmRollWarningCode code, String message) {}
