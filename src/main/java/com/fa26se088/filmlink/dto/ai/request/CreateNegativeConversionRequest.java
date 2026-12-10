package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * UC78, BR-72: loại âm bản đi kèm file ảnh (multipart part {@code file}).
 *
 * @param filmType {@code C41} (âm bản màu) hoặc {@code BW} (âm bản đen trắng)
 */
public record CreateNegativeConversionRequest(
    @Schema(example = "C41", allowableValues = {"C41", "BW"})
        @NotBlank(message = "Chọn loại phim C41 hoặc BW.")
        @Pattern(regexp = "C41|BW", message = "Loại phim phải là C41 hoặc BW.")
        String filmType) {}
