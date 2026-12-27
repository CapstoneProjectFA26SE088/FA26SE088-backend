package com.fa26se088.filmlink.dto.lab.response;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;

/**
 * Một đơn trong lịch sử của khách tại lab (UC14). Chi tiết: {@code GET /api/v1/lab/orders/{id}}.
 *
 * @param totalVnd giá chốt; chưa chốt thì giá tạm tính
 */
public record LabCustomerOrderResponse(
    Long orderId,
    String orderCode,
    ServiceOrderStatus status,
    Instant createdAt,
    long rollCount,
    long totalVnd) {}
