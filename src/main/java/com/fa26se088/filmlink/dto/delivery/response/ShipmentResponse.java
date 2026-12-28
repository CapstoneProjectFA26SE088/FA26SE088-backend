package com.fa26se088.filmlink.dto.delivery.response;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import com.fa26se088.filmlink.entity.delivery.enums.ShippingType;
import java.time.Instant;
import java.util.List;

/** Thông tin chi tiết vận đơn kèm lịch sử trạng thái (UC21, UC27). */
public record ShipmentResponse(
    Long id,
    Long serviceOrderId,
    ShipmentDirection direction,
    ShippingType shippingType,
    String provider,
    ShipmentIntegrationMode integrationMode,
    String providerOrderCode,
    ShipmentStatus status,
    Long estimatedFeeVnd,
    Long actualFeeVnd,
    ShipmentFeePayer feePayer,
    String recipientAddressLine,
    String recipientDistrict,
    String recipientProvince,
    String recipientPhone,
    Instant createdAt,
    Instant updatedAt,
    List<ShipmentStatusEventResponse> events) {}
