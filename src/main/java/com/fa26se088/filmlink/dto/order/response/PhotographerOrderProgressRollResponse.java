package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * UC25 (N-10): tiến độ một cuộn phim cho Photographer. Không có thông tin về link file gốc (BR-18);
 * link lấy ở Digital Film Archive (UC28).
 */
public record PhotographerOrderProgressRollResponse(
    @Schema(example = "Kodak Portra 400 · 120 · C-41 · Push +1") String displayName,
    FilmRollStatus status,
    long previewCount) {}
