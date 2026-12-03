package com.fa26se088.filmlink.dto.common.profile;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * BR-71: giá trị in. Khoảng giá trị ở {@link ProfileValidator}.
 *
 * @param brightness độ sáng bản in, -100..100
 * @param cyan cân màu cyan, -50..50
 * @param magenta cân màu magenta, -50..50
 * @param yellow cân màu yellow, -50..50
 * @param paperSurface bề mặt giấy; {@code null} được hiểu là {@link PaperSurface#LUSTRE}
 */
public record PrintProfile(
    @Schema(example = "5") int brightness,
    @Schema(example = "0") int cyan,
    @Schema(example = "0") int magenta,
    @Schema(example = "10") int yellow,
    @Schema(example = "MATTE") PaperSurface paperSurface) {}
