package com.fa26se088.filmlink.dto.lab.request;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * UC12: thay toàn bộ giờ mở cửa, đúng 7 ngày, mỗi ngày một lần. Service kiểm đủ ngày và trùng ngày
 * (không dùng {@code @Size}) để câu lỗi nêu rõ ngày sai.
 */
public record UpdateFilmLabOpeningHoursRequest(
    @NotNull @ArraySchema(minItems = 7, maxItems = 7)
        List<@NotNull @Valid FilmLabOpeningHourRequest> openingHours) {}
