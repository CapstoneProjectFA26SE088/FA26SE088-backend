package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * UC78, BR-72: cân bằng màu Photographer chấp nhận (gợi ý) hoặc đã chỉnh tay. Giá trị ngoài
 * -100..100 được kẹp về biên (như profile F-26), không báo lỗi.
 *
 * @param temperature âm = lạnh / xanh, dương = ấm / vàng
 * @param tint âm = xanh lá, dương = hồng / magenta
 */
public record SaveNegativeConversionRequest(
    @Schema(example = "12") @NotNull(message = "Thiếu temperature.") Integer temperature,
    @Schema(example = "-4") @NotNull(message = "Thiếu tint.") Integer tint) {}
