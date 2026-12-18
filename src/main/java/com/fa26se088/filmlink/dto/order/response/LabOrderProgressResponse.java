package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * UC22 (N-10): cây tiến trình đơn cho Film Lab Owner và Admin (N-11).
 *
 * @param currentStep bước đang ở {@code CURRENT}; {@code null} khi đơn đã đóng, hoặc đã huỷ và
 *     không còn phải trả phim
 * @param blocked chỉ có khi đơn {@code SUSPENDED}
 * @param steps luôn đủ chín bước, đúng thứ tự
 */
public record LabOrderProgressResponse(
    Long orderId,
    String orderCode,
    ServiceOrderStatus status,
    OrderProgressStepCode currentStep,
    OrderProgressBlockedResponse blocked,
    List<OrderProgressStepResponse> steps,
    List<OrderProgressRollResponse> rolls,
    OrderProgressRollSummaryResponse rollSummary,
    List<LabOrderActionResponse> actions,
    Instant generatedAt) {}
