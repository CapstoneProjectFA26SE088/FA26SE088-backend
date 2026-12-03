package com.fa26se088.filmlink.dto.common.profile;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * BR-71: giá trị scan. Khoảng giá trị ở {@link ProfileValidator}.
 *
 * @param temperature nhiệt độ màu, -100..100
 * @param tint tint xanh lá / hồng, -100..100
 * @param saturation độ bão hoà, -100..100
 * @param contrast độ tương phản, -100..100
 * @param density mật độ (EV), -2.0..2.0, bước 0.1
 */
public record ScanProfile(
    @Schema(example = "30") int temperature,
    @Schema(example = "0") int tint,
    @Schema(example = "-10") int saturation,
    @Schema(example = "-20") int contrast,
    @Schema(example = "0.3") BigDecimal density) {}
