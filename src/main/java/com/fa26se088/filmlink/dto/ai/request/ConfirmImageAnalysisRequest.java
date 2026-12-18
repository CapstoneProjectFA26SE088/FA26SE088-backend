package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC40, BR-67: Photographer xác nhận (hoặc sửa) gợi ý của AI.
 *
 * @param styleTags tag giữ lại, chỉ lấy trong bộ cố định (có thể rỗng = bỏ hết gợi ý)
 * @param filmStockId dòng phim đúng; khác gợi ý → ghi nhận là sửa ({@code corrected_*}); {@code
 *     null} hoặc bằng gợi ý → không ghi sửa
 */
public record ConfirmImageAnalysisRequest(
    @Schema(example = "[\"portrait\", \"warm-tone\"]")
        @NotNull(message = "Thiếu styleTags.")
        @Size(max = 12, message = "Tối đa 12 tag.")
        List<@NotNull(message = "Tag không được rỗng.") String> styleTags,
    @Schema(example = "7", nullable = true) @Positive Long filmStockId) {}
