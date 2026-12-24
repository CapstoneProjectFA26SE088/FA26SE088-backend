package com.fa26se088.filmlink.dto.dashboard.response;

import java.time.Instant;

/** Một đơn dịch vụ đóng đứng sau số liệu báo cáo doanh thu của Film Lab (UC15). */
public record LabRevenueOrderResponse(
    long orderId,
    String orderCode,
    Instant closedAt,
    String paymentMethod,
    long serviceValueVnd,
    long commissionVnd,
    long netRevenueVnd) {}
