package com.fa26se088.filmlink.service.delivery.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.TrackingEvent;
import com.fa26se088.filmlink.dto.delivery.request.CreateOrderShipmentCommand;
import com.fa26se088.filmlink.dto.delivery.request.EnableManualModeRequest;
import com.fa26se088.filmlink.dto.delivery.request.ManualShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.request.ShipmentRequest;
import com.fa26se088.filmlink.dto.delivery.request.SimulateShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResult;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentStatusEventResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.delivery.Shipment;
import com.fa26se088.filmlink.entity.delivery.ShipmentStatusEvent;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.delivery.ShipmentRepository;
import com.fa26se088.filmlink.repository.delivery.ShipmentStatusEventRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.DeliveryProvider;
import com.fa26se088.filmlink.service.delivery.DeliveryProviderRegistry;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import com.fa26se088.filmlink.service.delivery.event.ShipmentLostEvent;
import com.fa26se088.filmlink.service.delivery.impl.ShipmentOrderContactReader.OrderContact;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Triển khai quản lý vận đơn giao nhận phim, webhook đối tác và điều phối thủ công (UC21, UC27, BR-41). */
@Slf4j
@Service
public class ShipmentServiceImpl implements ShipmentService {

  public static final String FRAGILE_FILM_NOTE = "Tránh nhiệt độ cao, không soi X-quang";

  private static final int DEFAULT_WEIGHT_GRAM = 300;
  private static final long[] RETRY_BACKOFF_MS = {200L, 500L, 1000L};

  private final ShipmentRepository shipmentRepository;
  private final ShipmentStatusEventRepository eventRepository;
  private final DeliveryProviderRegistry providerRegistry;
  private final ShipmentOrderContactReader contactReader;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final String defaultProviderCode;

  public ShipmentServiceImpl(
      ShipmentRepository shipmentRepository,
      ShipmentStatusEventRepository eventRepository,
      DeliveryProviderRegistry providerRegistry,
      ShipmentOrderContactReader contactReader,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      @Value("${delivery.default-provider:mock}") String defaultProviderCode) {
    this.shipmentRepository = shipmentRepository;
    this.eventRepository = eventRepository;
    this.providerRegistry = providerRegistry;
    this.contactReader = contactReader;
    this.auditLogService = auditLogService;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
    this.defaultProviderCode =
        defaultProviderCode == null || defaultProviderCode.isBlank()
            ? "mock"
            : defaultProviderCode.trim().toLowerCase(Locale.ROOT);
  }

  /**
   * UC21, UC27, R-04: tạo vận đơn mới trong transaction riêng ({@code REQUIRES_NEW}); thử lại tối
   * đa 3 lần với đối tác, nếu cả 3 lần thất bại thì chuyển chế độ {@code MANUAL} và báo hai bên.
   */
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public ShipmentResponse createOrderShipment(CreateOrderShipmentCommand command) {
    if (shipmentRepository.existsByServiceOrderIdAndDirectionAndStatusNot(
        command.serviceOrderId(), command.direction(), ShipmentStatus.CANCELLED)) {
      List<Shipment> existing =
          shipmentRepository.findByServiceOrderIdOrderByCreatedAtAscIdAsc(command.serviceOrderId());
      return existing.stream()
          .filter(
              s ->
                  s.getDirection() == command.direction()
                      && s.getStatus() != ShipmentStatus.CANCELLED)
          .findFirst()
          .map(this::toResponse)
          .orElseThrow();
    }

    Instant now = clock.instant();
    String providerCode = defaultProviderCode;
    Optional<DeliveryProvider> providerOpt = providerRegistry.find(providerCode);

    ShipmentRequest providerRequest =
        new ShipmentRequest(
            command.orderCode() + "-" + command.direction().name(),
            command.sender(),
            command.receiver(),
            DEFAULT_WEIGHT_GRAM,
            0L,
            Math.max(0L, command.declaredValueVnd()),
            FRAGILE_FILM_NOTE);

    ShipmentResult result = null;
    if (providerOpt.isPresent()) {
      result = createWithRetries(providerOpt.get(), providerRequest, command.orderCode());
    } else {
      log.warn(
          "Không tìm thấy đối tác vận chuyển '{}' trong registry, chuyển đơn {} sang MANUAL.",
          providerCode,
          command.orderCode());
    }

    Shipment shipment = new Shipment();
    shipment.setServiceOrderId(command.serviceOrderId());
    shipment.setDirection(command.direction());
    shipment.setShippingType(command.shippingType());
    shipment.setProvider(providerCode.toUpperCase(Locale.ROOT));
    shipment.setStatus(ShipmentStatus.CREATED);
    shipment.setFeePayer(
        command.feePayer() != null ? command.feePayer() : ShipmentFeePayer.PHOTOGRAPHER);
    shipment.setCodAmountVnd(0L);
    shipment.setRecipientAddressLine(safeField(command.receiver().street(), "Tại Film Lab", 255));
    shipment.setRecipientDistrict(safeField(command.receiver().districtCode(), "N/A", 100));
    shipment.setRecipientProvince(safeField(command.receiver().provinceCode(), "N/A", 100));
    shipment.setRecipientPhone(safeField(command.receiver().phone(), "0000000000", 15));

    if (result != null) {
      shipment.setIntegrationMode(ShipmentIntegrationMode.API);
      shipment.setProviderOrderCode(result.providerOrderId());
      shipment.setEstimatedFeeVnd(result.fee());
      shipment.setActualFeeVnd(result.fee());
    } else {
      shipment.setIntegrationMode(ShipmentIntegrationMode.MANUAL);
      shipment.setProviderOrderCode(null);
    }

    Shipment saved = shipmentRepository.saveAndFlush(shipment);
    recordEvent(
        saved.getId(),
        ShipmentStatus.CREATED,
        result != null ? "CREATED" : "MANUAL_FALLBACK",
        now,
        null);

    if (saved.getIntegrationMode() == ShipmentIntegrationMode.MANUAL) {
      String title = "Vận đơn chuyển sang bàn giao thủ công (" + command.orderCode() + ")";
      String body =
          "Không thể tạo vận đơn tự động với đối tác giao nhận cho đơn "
              + command.orderCode()
              + ". Vui lòng phối hợp bàn giao thủ công; Admin đã được thông báo.";
      if (command.photographerAccountId() != null) {
        eventPublisher.publishEvent(
            new com.fa26se088.filmlink.service.notification.event.NotificationEvent(
                command.photographerAccountId(), NotificationType.ORDER_STATUS, title, body, null));
      }
      if (command.labOwnerAccountId() != null) {
        eventPublisher.publishEvent(
            new com.fa26se088.filmlink.service.notification.event.NotificationEvent(
                command.labOwnerAccountId(), NotificationType.ORDER_STATUS, title, body, null));
      }
    }

    return toResponse(saved);
  }

  /** UC21: huỷ các vận đơn ở trạng thái CREATED hoặc PICKING_UP khi đơn dịch vụ bị huỷ. */
  @Override
  @Transactional
  public void cancelForOrder(Long serviceOrderId, String reason) {
    List<Shipment> shipments =
        shipmentRepository.findByServiceOrderIdOrderByCreatedAtAscIdAsc(serviceOrderId);
    Instant now = clock.instant();
    for (Shipment s : shipments) {
      Shipment locked = shipmentRepository.findByIdForUpdate(s.getId()).orElse(null);
      if (locked == null) {
        continue;
      }
      if (locked.getStatus() != ShipmentStatus.CREATED
          && locked.getStatus() != ShipmentStatus.PICKING_UP) {
        log.info(
            "Bỏ qua huỷ vận đơn #{} (đơn #{}) vì đang ở trạng thái {}.",
            locked.getId(),
            serviceOrderId,
            locked.getStatus());
        continue;
      }
      if (locked.getIntegrationMode() == ShipmentIntegrationMode.API
          && locked.getProviderOrderCode() != null) {
        providerRegistry
            .find(locked.getProvider())
            .ifPresent(
                provider -> {
                  try {
                    provider.cancel(locked.getProviderOrderCode());
                  } catch (RuntimeException ex) {
                    log.warn(
                        "Không thể gọi huỷ vận đơn {} trên đối tác {}: {}",
                        locked.getProviderOrderCode(),
                        locked.getProvider(),
                        ex.getMessage());
                  }
                });
      }
      locked.setStatus(ShipmentStatus.CANCELLED);
      shipmentRepository.saveAndFlush(locked);
      recordEvent(locked.getId(), ShipmentStatus.CANCELLED, "CANCELLED", now, null);
    }
  }

  /** UC21: tiếp nhận webhook đối tác, xác thực bí mật, chống trùng và chống lùi trạng thái. */
  @Override
  @Transactional
  public void handleWebhook(String providerCode, String rawBody, Map<String, String> headers) {
    DeliveryProvider provider =
        providerRegistry
            .find(providerCode)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.SHIPMENT_NOT_FOUND,
                        "Không tìm thấy đối tác vận chuyển: " + providerCode));

    TrackingEvent event;
    try {
      event = provider.parseWebhook(rawBody, headers);
    } catch (BusinessException ex) {
      throw ex;
    } catch (SecurityException ex) {
      throw new BusinessException(
          ErrorCode.DELIVERY_WEBHOOK_UNAUTHORIZED,
          "Xác thực webhook đối tác vận chuyển thất bại.");
    }

    if (event == null || event.providerOrderId() == null || event.status() == null) {
      log.info("Bỏ qua webhook từ {} không có trạng thái cần xử lý.", provider.code());
      return;
    }

    Optional<Shipment> found =
        shipmentRepository.findByProviderIgnoreCaseAndProviderOrderCode(
            provider.code(), event.providerOrderId());
    if (found.isEmpty()) {
      log.info(
          "Bỏ qua webhook từ {} cho mã vận đơn không tồn tại: {}",
          provider.code(),
          event.providerOrderId());
      return;
    }

    ShipmentStatus nextStatus = ShipmentStatus.fromDeliveryStatus(event.status());
    if (nextStatus == null) {
      return;
    }

    Shipment locked = shipmentRepository.findByIdForUpdate(found.get().getId()).orElseThrow();
    Instant occurredAt = event.occurredAt() != null ? event.occurredAt() : clock.instant();
    applyStatusUpdate(
        locked,
        nextStatus,
        event.status().name(),
        occurredAt,
        event.rawPayload());
  }

  @Override
  @Transactional(readOnly = true)
  public List<ShipmentResponse> getShipmentsForOrder(Long serviceOrderId) {
    List<Shipment> shipments =
        shipmentRepository.findByServiceOrderIdOrderByCreatedAtAscIdAsc(serviceOrderId);
    return toResponses(shipments);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ShipmentResponse> listAdminShipments(
      ShipmentStatus status, ShipmentIntegrationMode integrationMode, Long labId, Pageable pageable) {
    Page<Long> idPage =
        contactReader.findAdminShipmentIds(status, integrationMode, labId, pageable);
    if (idPage.isEmpty()) {
      return PageResponse.from(idPage.map(id -> null));
    }
    Map<Long, Shipment> byId =
        shipmentRepository.findAllById(idPage.getContent()).stream()
            .collect(Collectors.toMap(Shipment::getId, Function.identity()));
    Map<Long, List<ShipmentStatusEvent>> eventsByShipment =
        eventRepository.findByShipmentIdInOrderByOccurredAtAscIdAsc(idPage.getContent()).stream()
            .collect(Collectors.groupingBy(ShipmentStatusEvent::getShipmentId));

    Page<ShipmentResponse> mapped =
        idPage.map(
            id -> {
              Shipment s = byId.get(id);
              return mapShipment(s, eventsByShipment.getOrDefault(id, List.of()));
            });
    return PageResponse.from(mapped);
  }

  /** BR-41: Admin chuyển vận đơn từ chế độ API sang chế độ thủ công (MANUAL). */
  @Override
  @Transactional
  public ShipmentResponse enableManualMode(Long shipmentId, EnableManualModeRequest request) {
    Shipment shipment = requireShipmentForUpdate(shipmentId);
    if (shipment.getIntegrationMode() != ShipmentIntegrationMode.API
        || shipment.getStatus().isTerminal()) {
      throw new BusinessException(
          ErrorCode.SHIPMENT_STATUS_INVALID,
          "Chỉ có thể chuyển sang chế độ thủ công với vận đơn đang ở chế độ API và chưa kết thúc.");
    }
    String reason = request.reason().strip();
    shipment.setIntegrationMode(ShipmentIntegrationMode.MANUAL);
    Shipment saved = shipmentRepository.saveAndFlush(shipment);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SHIPMENT_MANUAL_MODE_ENABLED,
            AuditTargetType.SHIPMENT,
            saved.getId(),
            reason,
            Map.of("integrationMode", ShipmentIntegrationMode.API.name()),
            Map.of("integrationMode", ShipmentIntegrationMode.MANUAL.name(), "reason", reason)));

    return toResponse(saved);
  }

  /** BR-41: Admin cập nhật trạng thái cho vận đơn đang ở chế độ MANUAL. */
  @Override
  @Transactional
  public ShipmentResponse updateManualStatus(Long shipmentId, ManualShipmentStatusRequest request) {
    Shipment shipment = requireShipmentForUpdate(shipmentId);
    if (shipment.getIntegrationMode() != ShipmentIntegrationMode.MANUAL) {
      throw new BusinessException(
          ErrorCode.SHIPMENT_STATUS_INVALID,
          "Chỉ có thể cập nhật trạng thái thủ công khi vận đơn đang ở chế độ MANUAL.");
    }
    ShipmentStatus before = shipment.getStatus();
    if (!ShipmentStatus.canTransition(before, request.status()) || before == request.status()) {
      throw new BusinessException(
          ErrorCode.SHIPMENT_STATUS_INVALID,
          "Không thể chuyển trạng thái vận đơn từ " + before + " sang " + request.status() + ".");
    }
    String reason = request.reason().strip();
    Instant now = clock.instant();
    applyStatusUpdate(shipment, request.status(), "MANUAL_" + request.status().name(), now, null);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.SHIPMENT_STATUS_UPDATED,
            AuditTargetType.SHIPMENT,
            shipment.getId(),
            reason,
            Map.of("status", before.name()),
            Map.of("status", shipment.getStatus().name(), "reason", reason)));

    return toResponse(shipment);
  }

  /** UC21: Admin giả lập webhook chuyển trạng thái cho vận đơn MOCK (chặn GHN). */
  @Override
  @Transactional
  public ShipmentResponse simulateMockStatus(
      Long shipmentId, SimulateShipmentStatusRequest request) {
    Shipment shipment = requireShipmentForUpdate(shipmentId);
    if (!"MOCK".equalsIgnoreCase(shipment.getProvider())) {
      throw new BusinessException(
          ErrorCode.SHIPMENT_STATUS_INVALID,
          "Chỉ hỗ trợ giả lập trạng thái cho vận đơn dùng đối tác MOCK.");
    }
    Instant now = clock.instant();
    applyStatusUpdate(
        shipment, request.status(), "SIMULATE_" + request.status().name(), now, null);
    return toResponse(shipment);
  }

  private void applyStatusUpdate(
      Shipment shipment,
      ShipmentStatus nextStatus,
      String providerStatusCode,
      Instant occurredAt,
      String rawPayload) {
    if (eventRepository.existsByShipmentIdAndProviderStatusCodeAndOccurredAt(
        shipment.getId(), providerStatusCode, occurredAt)) {
      log.debug(
          "Bỏ qua sự kiện trùng lặp cho vận đơn #{}: {} @ {}",
          shipment.getId(),
          providerStatusCode,
          occurredAt);
      return;
    }

    recordEvent(shipment.getId(), nextStatus, providerStatusCode, occurredAt, rawPayload);

    ShipmentStatus previousStatus = shipment.getStatus();
    if (!ShipmentStatus.canTransition(previousStatus, nextStatus)) {
      log.info(
          "Bỏ qua chuyển trạng thái lùi/hậu kết thúc cho vận đơn #{}: {} -> {}",
          shipment.getId(),
          previousStatus,
          nextStatus);
      return;
    }

    if (previousStatus == nextStatus) {
      return;
    }

    shipment.setStatus(nextStatus);
    shipmentRepository.saveAndFlush(shipment);

    Optional<OrderContact> contactOpt = contactReader.findOrderContact(shipment.getServiceOrderId());
    if (contactOpt.isEmpty()) {
      return;
    }
    OrderContact contact = contactOpt.get();

    if (nextStatus == ShipmentStatus.LOST) {
      eventPublisher.publishEvent(
          new ShipmentLostEvent(
              shipment.getId(),
              contact.orderId(),
              shipment.getProvider(),
              shipment.getProviderOrderCode(),
              occurredAt));
      return;
    }

    if (shipment.getDirection() == ShipmentDirection.TO_LAB
        && nextStatus == ShipmentStatus.DELIVERED) {
      eventPublisher.publishEvent(
          new com.fa26se088.filmlink.service.notification.event.NotificationEvent(
              contact.labOwnerAccountId(),
              NotificationType.ORDER_STATUS,
              "Đơn vị vận chuyển đã giao phim tới Lab (" + contact.orderCode() + ")",
              "Vận đơn cho đơn "
                  + contact.orderCode()
                  + " đã giao tới Lab. Vui lòng chụp ảnh xác nhận nhận phim theo quy trình.",
              null));
      return;
    }

    eventPublisher.publishEvent(
        new com.fa26se088.filmlink.service.notification.event.NotificationEvent(
            contact.photographerAccountId(),
            NotificationType.ORDER_STATUS,
            "Cập nhật vận chuyển đơn " + contact.orderCode(),
            "Trạng thái vận đơn cho đơn "
                + contact.orderCode()
                + " vừa chuyển sang "
                + nextStatus.name()
                + ".",
            null));
  }

  private ShipmentResult createWithRetries(
      DeliveryProvider provider, ShipmentRequest request, String idempotencyKey) {
    for (int attempt = 0; attempt < RETRY_BACKOFF_MS.length; attempt++) {
      try {
        return provider.create(request, idempotencyKey);
      } catch (RuntimeException ex) {
        log.warn(
            "Gọi đối tác {} tạo vận đơn thất bại lần {}/3 cho {}: {}",
            provider.code(),
            attempt + 1,
            request.orderCode(),
            ex.getMessage());
        if (attempt < RETRY_BACKOFF_MS.length - 1) {
          sleepQuietly(RETRY_BACKOFF_MS[attempt]);
        }
      }
    }
    return null;
  }

  private static void sleepQuietly(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private void recordEvent(
      Long shipmentId,
      ShipmentStatus status,
      String providerStatusCode,
      Instant occurredAt,
      String rawPayload) {
    ShipmentStatusEvent event = new ShipmentStatusEvent();
    event.setShipmentId(shipmentId);
    event.setStatus(status);
    event.setProviderStatusCode(providerStatusCode);
    event.setOccurredAt(occurredAt);
    event.setRawPayload(rawPayload);
    event.setReceivedAt(clock.instant());
    eventRepository.save(event);
  }

  private Shipment requireShipmentForUpdate(Long shipmentId) {
    return shipmentRepository
        .findByIdForUpdate(shipmentId)
        .orElseThrow(
            () ->
                new BusinessException(ErrorCode.SHIPMENT_NOT_FOUND, "Không tìm thấy vận đơn."));
  }

  private ShipmentResponse toResponse(Shipment shipment) {
    List<ShipmentStatusEvent> events =
        eventRepository.findByShipmentIdOrderByOccurredAtAscIdAsc(shipment.getId());
    return mapShipment(shipment, events);
  }

  private List<ShipmentResponse> toResponses(List<Shipment> shipments) {
    if (shipments.isEmpty()) {
      return List.of();
    }
    List<Long> ids = shipments.stream().map(Shipment::getId).toList();
    Map<Long, List<ShipmentStatusEvent>> eventsByShipment =
        eventRepository.findByShipmentIdInOrderByOccurredAtAscIdAsc(ids).stream()
            .collect(Collectors.groupingBy(ShipmentStatusEvent::getShipmentId));
    return shipments.stream()
        .map(s -> mapShipment(s, eventsByShipment.getOrDefault(s.getId(), List.of())))
        .toList();
  }

  private static ShipmentResponse mapShipment(
      Shipment shipment, List<ShipmentStatusEvent> events) {
    List<ShipmentStatusEventResponse> eventDtos =
        events.stream()
            .map(
                e ->
                    new ShipmentStatusEventResponse(
                        e.getId(),
                        e.getStatus(),
                        e.getProviderStatusCode(),
                        e.getOccurredAt(),
                        e.getReceivedAt()))
            .toList();
    return new ShipmentResponse(
        shipment.getId(),
        shipment.getServiceOrderId(),
        shipment.getDirection(),
        shipment.getShippingType(),
        shipment.getProvider(),
        shipment.getIntegrationMode(),
        shipment.getProviderOrderCode(),
        shipment.getStatus(),
        shipment.getEstimatedFeeVnd(),
        shipment.getActualFeeVnd(),
        shipment.getFeePayer(),
        shipment.getRecipientAddressLine(),
        shipment.getRecipientDistrict(),
        shipment.getRecipientProvince(),
        shipment.getRecipientPhone(),
        shipment.getCreatedAt(),
        shipment.getUpdatedAt(),
        eventDtos);
  }

  private static String safeField(String value, String fallback, int maxLen) {
    String v = value == null || value.isBlank() ? fallback : value.trim();
    return v.length() > maxLen ? v.substring(0, maxLen) : v;
  }
}
