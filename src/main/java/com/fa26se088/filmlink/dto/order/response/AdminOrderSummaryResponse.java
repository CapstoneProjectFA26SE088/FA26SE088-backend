package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;

/**
 * Một dòng trong danh sách đơn của Admin (UC56, N-11).
 *
 * @param finalTotalVnd {@code null} khi lab chưa chốt giá (UC23)
 * @param promisedReturnAt {@code null} khi lab chưa xác nhận ngày hẹn trả (UC69)
 * @param overdue đơn {@code IN_PROCESSING} hoặc {@code AWAITING_MACHINE_ASSIGNMENT} đã quá {@code
 *     promisedReturnAt}
 */
public record AdminOrderSummaryResponse(
    Long id,
    String orderCode,
    ServiceOrderStatus status,
    AdminOrderLabBriefResponse lab,
    AdminOrderPhotographerResponse photographer,
    PaymentMethod paymentMethod,
    ServiceTier serviceTier,
    long rollCount,
    Long estimatedTotalVnd,
    Long finalTotalVnd,
    Instant createdAt,
    Instant promisedReturnAt,
    boolean overdue) {}
