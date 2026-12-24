package com.fa26se088.filmlink.service.delivery.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Sự kiện vận đơn bị thất lạc ({@code LOST}) từ webhook đối tác hoặc Admin cập nhật thủ công
 * (UC21, UC27).
 *
 * <p>Domain {@code delivery} (tầng 2) phát sự kiện này; domain {@code order} (tầng 3) lắng nghe để
 * chuyển đơn liên quan sang {@code SUSPENDED} và thông báo cho các bên liên quan.
 *
 * @param shipmentId id vận đơn bị thất lạc
 * @param serviceOrderId id đơn dịch vụ gắn với vận đơn
 * @param provider mã đối tác vận chuyển (GHN, MOCK, ...)
 * @param providerOrderCode mã vận đơn phía đối tác (có thể {@code null} ở chế độ MANUAL)
 * @param occurredAt thời điểm ghi nhận thất lạc (UTC)
 */
public record ShipmentLostEvent(
    Long shipmentId,
    Long serviceOrderId,
    String provider,
    String providerOrderCode,
    Instant occurredAt) {

  public ShipmentLostEvent {
    Objects.requireNonNull(shipmentId, "shipmentId");
    Objects.requireNonNull(serviceOrderId, "serviceOrderId");
    Objects.requireNonNull(provider, "provider");
    Objects.requireNonNull(occurredAt, "occurredAt");
  }
}
