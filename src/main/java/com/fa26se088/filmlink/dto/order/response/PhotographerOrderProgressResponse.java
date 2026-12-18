package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * UC25 (N-10): cây tiến trình đơn cho Photographer. Mã bước và trạng thái giống {@link
 * LabOrderProgressResponse}; nhãn và ghi chú viết theo góc nhìn khách.
 *
 * @param currentStep bước đang ở {@code CURRENT}; {@code null} khi đơn đã đóng, hoặc đã huỷ và
 *     không còn phải trả phim
 * @param blocked chỉ có khi đơn {@code SUSPENDED}
 * @param steps luôn đủ chín bước, đúng thứ tự
 * @param rolls theo thứ tự cuộn trong đơn
 * @param actions luôn rỗng
 */
public record PhotographerOrderProgressResponse(
    Long orderId,
    String orderCode,
    ServiceOrderStatus status,
    OrderProgressStepCode currentStep,
    OrderProgressBlockedResponse blocked,
    List<OrderProgressStepResponse> steps,
    List<PhotographerOrderProgressRollResponse> rolls,
    List<LabOrderActionResponse> actions,
    Instant generatedAt) {}
