package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Các trường form (multipart) của {@code POST /api/v1/ai/simulations}; file ảnh là part {@code file}.
 *
 * <p>{@code pushPullStops} cố ý <b>không</b> có {@code @Min}/{@code @Max}: ngoài −1 … +2 phải trả 422
 * MSG41 (TC-F25-03), không phải 400.
 */
public record CreateFilmSimulationRequest(
    @Schema(description = "id dòng phim (GET /api/v1/ai/simulations/film-stocks)", example = "2")
        @NotNull
        Long filmStockId,
    @Schema(
            description = "Khung ảnh",
            allowableValues = {"35MM", "120_645", "120_66", "120_67"},
            example = "35MM")
        @NotBlank
        String formatPreset,
    @Schema(description = "Push/pull theo stop, −1 … +2 (0 = chụp đúng ISO)", example = "1")
        @NotNull
        Integer pushPullStops) {}
