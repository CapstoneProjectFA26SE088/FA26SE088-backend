package com.fa26se088.filmlink.dto.delivery.request;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Yêu cầu Admin cập nhật trạng thái vận đơn ở chế độ MANUAL (BR-41). */
public record ManualShipmentStatusRequest(
    @NotNull(message = "Trạng thái vận đơn mới không được để trống.") ShipmentStatus status,
    @NotBlank(message = "Lý do cập nhật trạng thái không được để trống.")
        @Size(min = 10, max = 500, message = "Lý do cập nhật trạng thái phải từ 10 đến 500 ký tự.")
        String reason) {}
