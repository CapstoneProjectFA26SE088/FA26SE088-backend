package com.fa26se088.filmlink.dto.order.response;

import java.time.Instant;
import java.util.List;

/**
 * UC22 (N-10): một bước chính trong cây tiến trình đơn.
 *
 * @param at thời điểm xong bước, chỉ có khi {@code DONE}; {@code null} cả khi hệ thống không có mốc
 * @param dueAt hạn của bước, chỉ có khi {@code CURRENT}
 * @param overdue bước {@code CURRENT} đã quá {@code dueAt}
 * @param children sáu công đoạn của bước {@code PROCESSING}; các bước khác rỗng
 */
public record OrderProgressStepResponse(
    OrderProgressStepCode code,
    String label,
    OrderProgressState state,
    Instant at,
    Instant dueAt,
    boolean overdue,
    String note,
    List<OrderProgressStageResponse> children) {}
