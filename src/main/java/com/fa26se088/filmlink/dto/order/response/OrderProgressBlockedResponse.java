package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;

/** BR-36 (N-10): đơn đang {@code SUSPENDED}, không thao tác được. */
public record OrderProgressBlockedResponse(
    String reason, ServiceOrderStatus statusBeforeSuspension) {}
