package com.fa26se088.filmlink.dto.delivery.request;

import com.fa26se088.filmlink.dto.delivery.ContactAddress;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShippingType;

/** Lệnh nội bộ tạo vận đơn cho đơn dịch vụ từ domain {@code order} gọi xuống {@code delivery}. */
public record CreateOrderShipmentCommand(
    Long serviceOrderId,
    String orderCode,
    Long filmLabId,
    Long photographerAccountId,
    Long labOwnerAccountId,
    ShipmentDirection direction,
    ShippingType shippingType,
    ContactAddress sender,
    ContactAddress receiver,
    long declaredValueVnd,
    ShipmentFeePayer feePayer) {}
