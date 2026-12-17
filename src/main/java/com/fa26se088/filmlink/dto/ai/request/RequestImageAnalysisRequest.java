package com.fa26se088.filmlink.dto.ai.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * UC40: yêu cầu phân tích (lại) các ảnh xem trước của một cuộn trong Digital Film Archive.
 *
 * @param archiveRollId id dòng archive ({@code archiveRollId} trong {@code GET /api/v1/me/archive})
 */
public record RequestImageAnalysisRequest(
    @Schema(example = "12") @NotNull(message = "Thiếu archiveRollId.") @Positive
        Long archiveRollId) {}
