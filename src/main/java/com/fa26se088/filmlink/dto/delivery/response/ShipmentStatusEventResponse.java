package com.fa26se088.filmlink.dto.delivery.response;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import java.time.Instant;

/** Một mốc lịch sử trạng thái vận đơn (UC21). */
public record ShipmentStatusEventResponse(
    Long id,
    ShipmentStatus status,
    String providerStatusCode,
    Instant occurredAt,
    Instant receivedAt) {}
