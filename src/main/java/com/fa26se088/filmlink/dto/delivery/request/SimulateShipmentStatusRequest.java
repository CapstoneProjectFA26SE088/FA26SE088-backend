package com.fa26se088.filmlink.dto.delivery.request;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import jakarta.validation.constraints.NotNull;

/** Yêu cầu Admin giả lập webhook chuyển trạng thái cho vận đơn MOCK (UC21). */
public record SimulateShipmentStatusRequest(
    @NotNull(message = "Trạng thái giả lập không được để trống.") ShipmentStatus status) {}
