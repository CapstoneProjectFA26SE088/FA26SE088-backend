package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * UC26 (N-10): tiến độ của một cuộn phim.
 *
 * @param readyForDelivery BR-08: cuộn {@code RECEIVED} có ảnh xem trước và link file gốc đã kiểm
 * @param deliveredAt {@code null} khi đơn chưa giao scan
 * @param warnings mã cảnh báo của cuộn (N-05); câu hiển thị lấy ở chi tiết đơn
 */
public record OrderProgressRollResponse(
    Long rollId,
    Short rollSequence,
    @Schema(example = "Kodak Portra 400 · 120 · C-41 · Push +1") String displayName,
    FilmRollStatus status,
    long previewCount,
    boolean fullResolutionLinkSet,
    boolean readyForDelivery,
    Instant deliveredAt,
    List<FilmRollWarningCode> warnings) {}
