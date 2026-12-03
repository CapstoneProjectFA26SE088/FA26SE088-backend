package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UC77: Photographer mô tả màu mong muốn để AI đề xuất profile scan + in.
 *
 * @param filmLabId lab sẽ đặt đơn (lấy profile mặc định của lab khi AI không khả dụng)
 * @param description 1–300 ký tự, tiếng Việt hoặc tiếng Anh; rỗng → MSG02, quá 300 → MSG08
 */
public record SuggestScanPrintProfileRequest(
    @NotNull Long filmLabId,
    @Schema(example = "ấm, tương phản mềm, in giấy mờ")
        @NotBlank(message = "MSG02: Vui lòng mô tả màu mong muốn.")
        @Size(max = 300, message = "MSG08: Mô tả tối đa 300 ký tự.")
        String description) {}
