package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.event.ShipmentLostEvent;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC21, UC27: lắng nghe {@link ShipmentLostEvent} từ domain {@code delivery} (tầng 2) để tạm ngưng
 * đơn dịch vụ ({@code SUSPENDED}, lưu {@code status_before_suspension}) và thông báo cho
 * Photographer mở khiếu nại {@code LOST_IN_TRANSIT}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ShipmentLostOrderListener {

  private final ServiceOrderRepository serviceOrderRepository;
  private final FilmLabService filmLabService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;

  @EventListener
  @Transactional
  public void onShipmentLost(ShipmentLostEvent event) {
    ServiceOrder order =
        serviceOrderRepository.findByIdForUpdate(event.serviceOrderId()).orElse(null);
    if (order == null
        || !ServiceOrderSuspensionListener.SUSPENDABLE_STATUSES.contains(order.getStatus())) {
      return;
    }

    ServiceOrderStatus before = order.getStatus();
    order.setStatusBeforeSuspension(before);
    order.setStatus(ServiceOrderStatus.SUSPENDED);
    order = serviceOrderRepository.saveAndFlush(order);

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("status", ServiceOrderStatus.SUSPENDED.name());
    after.put("statusBeforeSuspension", before.name());
    after.put("shipmentId", event.shipmentId());
    after.put("provider", event.provider());
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_SUSPENDED,
            AuditTargetType.SERVICE_ORDER,
            order.getId(),
            "Vận đơn #" + event.shipmentId() + " bị thất lạc trong quá trình vận chuyển (LOST)",
            Map.of("status", before.name()),
            after));

    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " tạm ngưng do thất lạc vận chuyển",
            "Vận đơn của đơn "
                + order.getOrderCode()
                + " bị đối tác báo thất lạc (LOST). Đơn tạm ngưng; bạn có thể mở khiếu nại"
                + " LOST_IN_TRANSIT để được hỗ trợ.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            lab.ownerAccountId(),
            NotificationType.ORDER_STATUS,
            "Đơn " + order.getOrderCode() + " tạm ngưng do thất lạc vận chuyển",
            "Vận đơn của đơn "
                + order.getOrderCode()
                + " bị báo thất lạc (LOST). Đơn đã chuyển sang SUSPENDED.",
            null));
    log.info(
        "ShipmentLostEvent for shipment {}: order {} suspended from {}",
        event.shipmentId(),
        order.getId(),
        before);
  }
}
