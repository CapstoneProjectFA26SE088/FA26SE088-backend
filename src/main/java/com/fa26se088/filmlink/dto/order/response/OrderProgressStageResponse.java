package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import java.time.Instant;

/**
 * BR-07 (N-10): một công đoạn con của bước {@code PROCESSING}.
 *
 * @param at thời điểm ghi công đoạn (bản ghi còn hiệu lực); {@code null} khi chưa tới
 */
public record OrderProgressStageResponse(
    ProcessingStage code, String label, OrderProgressState state, Instant at) {}
