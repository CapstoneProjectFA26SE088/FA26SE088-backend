package com.fa26se088.filmlink.service.delivery.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.delivery.ContactAddress;
import com.fa26se088.filmlink.dto.delivery.request.CreateOrderShipmentCommand;
import com.fa26se088.filmlink.dto.delivery.request.ShipmentRequest;
import com.fa26se088.filmlink.dto.delivery.request.SimulateShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResult;
import com.fa26se088.filmlink.entity.delivery.Shipment;
import com.fa26se088.filmlink.entity.delivery.enums.DeliveryStatus;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import com.fa26se088.filmlink.entity.delivery.enums.ShippingType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.delivery.ShipmentRepository;
import com.fa26se088.filmlink.repository.delivery.ShipmentStatusEventRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.DeliveryProvider;
import com.fa26se088.filmlink.service.delivery.DeliveryProviderRegistry;
import com.fa26se088.filmlink.service.delivery.MockDeliveryProvider;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/** Unit tests cho P06 · ShipmentServiceImpl & MockDeliveryProvider (UC21, UC27, R-04). */
@ExtendWith(MockitoExtension.class)
class ShipmentServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-24T02:00:00Z");

  @Mock private ShipmentRepository shipmentRepository;
  @Mock private ShipmentStatusEventRepository eventRepository;
  @Mock private DeliveryProviderRegistry providerRegistry;
  @Mock private ShipmentOrderContactReader contactReader;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private Clock clock;
  private ShipmentServiceImpl service;

  @BeforeEach
  void setUp() {
    clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    service =
        new ShipmentServiceImpl(
            shipmentRepository,
            eventRepository,
            providerRegistry,
            contactReader,
            auditLogService,
            eventPublisher,
            clock,
            "mock");
  }

  @Test
  @DisplayName("P06-U1 Tạo vận đơn gửi đúng ghi chú dễ vỡ và lưu mã MOCK-*")
  void createOrderShipment_sendsFragileNoteAndPersistsApiMode() {
    DeliveryProvider mockProvider = mock(DeliveryProvider.class);
    when(providerRegistry.find("mock")).thenReturn(Optional.of(mockProvider));
    when(mockProvider.create(any(ShipmentRequest.class), anyString()))
        .thenReturn(new ShipmentResult("MOCK-1234ABCD", "MOCK-1234ABCD", 25_000L, DeliveryStatus.CREATED));
    when(shipmentRepository.saveAndFlush(any(Shipment.class)))
        .thenAnswer(
            inv -> {
              Shipment s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 10L);
              return s;
            });
    when(eventRepository.findByShipmentIdOrderByOccurredAtAscIdAsc(10L)).thenReturn(List.of());

    ShipmentResponse res = service.createOrderShipment(sampleCommand());

    assertThat(res.integrationMode()).isEqualTo(ShipmentIntegrationMode.API);
    assertThat(res.providerOrderCode()).isEqualTo("MOCK-1234ABCD");
    assertThat(res.actualFeeVnd()).isEqualTo(25_000L);

    ArgumentCaptor<ShipmentRequest> reqCaptor = ArgumentCaptor.forClass(ShipmentRequest.class);
    verify(mockProvider).create(reqCaptor.capture(), anyString());
    assertThat(reqCaptor.getValue().note()).isEqualTo("Tránh nhiệt độ cao, không soi X-quang");
  }

  @Test
  @DisplayName("P06-U2 R-04 Đối tác lỗi 3 lần -> fallback MANUAL và thông báo cả Photographer lẫn Lab")
  void createOrderShipment_threeFailures_fallsBackToManualAndNotifiesBothParties() {
    DeliveryProvider failingProvider = mock(DeliveryProvider.class);
    when(providerRegistry.find("mock")).thenReturn(Optional.of(failingProvider));
    when(failingProvider.create(any(ShipmentRequest.class), anyString()))
        .thenThrow(new RuntimeException("Connection timeout"));
    when(shipmentRepository.saveAndFlush(any(Shipment.class)))
        .thenAnswer(
            inv -> {
              Shipment s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 11L);
              return s;
            });
    when(eventRepository.findByShipmentIdOrderByOccurredAtAscIdAsc(11L)).thenReturn(List.of());

    ShipmentResponse res = service.createOrderShipment(sampleCommand());

    verify(failingProvider, times(3)).create(any(ShipmentRequest.class), anyString());
    assertThat(res.integrationMode()).isEqualTo(ShipmentIntegrationMode.MANUAL);
    assertThat(res.providerOrderCode()).isNull();
    verify(eventPublisher, times(2)).publishEvent(any(NotificationEvent.class));
  }

  @Test
  @DisplayName("P06-U3 MockDeliveryProvider fail-closed 401 khi MOCK_WEBHOOK_SECRET rỗng hoặc sai secret")
  void mockWebhook_blankOrWrongSecret_throwsUnauthorized() {
    MockDeliveryProvider blankSecretProvider =
        new MockDeliveryProvider(new ObjectMapper(), clock, "");
    assertThatThrownBy(
            () ->
                blankSecretProvider.parseWebhook(
                    "{\"providerOrderCode\":\"MOCK-1\",\"status\":\"DELIVERED\"}",
                    Map.of("X-Webhook-Secret", "any")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DELIVERY_WEBHOOK_UNAUTHORIZED));

    MockDeliveryProvider configuredProvider =
        new MockDeliveryProvider(new ObjectMapper(), clock, "top-secret-123");
    assertThatThrownBy(
            () ->
                configuredProvider.parseWebhook(
                    "{\"providerOrderCode\":\"MOCK-1\",\"status\":\"DELIVERED\"}",
                    Map.of("X-Webhook-Secret", "wrong")))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DELIVERY_WEBHOOK_UNAUTHORIZED));
  }

  @Test
  @DisplayName("P06-U4 Simulate bị chặn trên vận đơn GHN (409 SHIPMENT_STATUS_INVALID)")
  void simulateMockStatus_onGhnShipment_throwsConflict() {
    Shipment ghnShipment = new Shipment();
    ReflectionTestUtils.setField(ghnShipment, "id", 20L);
    ghnShipment.setProvider("GHN");
    ghnShipment.setStatus(ShipmentStatus.CREATED);
    when(shipmentRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(ghnShipment));

    assertThatThrownBy(
            () ->
                service.simulateMockStatus(
                    20L, new SimulateShipmentStatusRequest(ShipmentStatus.DELIVERED)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SHIPMENT_STATUS_INVALID));
  }

  private static CreateOrderShipmentCommand sampleCommand() {
    ContactAddress sender =
        new ContactAddress("Photographer", "0901234567", "12 Le Loi", null, "Quan 1", "TP Ho Chi Minh");
    ContactAddress receiver =
        new ContactAddress("Saigon Lab", "0907654321", "45 Nguyen Hue", null, "Quan 1", "TP Ho Chi Minh");
    return new CreateOrderShipmentCommand(
        100L,
        "ORD-P06-01",
        5L,
        1L,
        2L,
        ShipmentDirection.TO_LAB,
        ShippingType.PICKUP,
        sender,
        receiver,
        200_000L,
        ShipmentFeePayer.PHOTOGRAPHER);
  }
}
