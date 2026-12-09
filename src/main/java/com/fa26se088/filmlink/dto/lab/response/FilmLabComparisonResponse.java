package com.fa26se088.filmlink.dto.lab.response;

import java.util.List;

/** UC17: so sánh 2–3 lab cạnh nhau; {@code labs} giữ đúng thứ tự {@code ids} đã gửi. */
public record FilmLabComparisonResponse(List<FilmLabComparisonItemResponse> labs) {}
