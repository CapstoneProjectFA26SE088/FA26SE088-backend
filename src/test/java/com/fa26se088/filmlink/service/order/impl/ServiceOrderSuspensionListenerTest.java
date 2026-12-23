package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.account.event.AccountUnlockedEvent;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ServiceOrderSuspensionListenerTest {

  @Mock private ServiceOrderRepository serviceOrderRepository;
  @Mock private FilmLabService filmLabService;
  @Mock private LabAccessService labAccessService;
  @Mock private UserAccountService userAccountService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private OrderShipmentStatusReader orderShipmentStatusReader;

  private ServiceOrderSuspensionListener listener;

  @BeforeEach
  void setUp() {
    listener =
        new ServiceOrderSuspensionListener(
            serviceOrderRepository,
            filmLabService,
            labAccessService,
            userAccountService,
            auditLogService,
            eventPublisher,
            orderShipmentStatusReader);
  }

  @Test
  @DisplayName("C1-01 unlock does not resume SUSPENDED order when shipment is LOST")
  void onAccountUnlocked_keepsOrderSuspendedWhenShipmentIsLost() {
    ServiceOrder order = new ServiceOrder();
    ReflectionTestUtils.setField(order, "id", 50L);
    order.setOrderCode("ORD-50");
    order.setPhotographerAccountId(10L);
    order.setFilmLabId(20L);
    order.setStatus(ServiceOrderStatus.SUSPENDED);
    order.setStatusBeforeSuspension(ServiceOrderStatus.AWAITING_FILM);

    when(serviceOrderRepository.findIdsByPhotographerAccountIdAndStatusIn(
            10L, Set.of(ServiceOrderStatus.SUSPENDED)))
        .thenReturn(List.of(50L));
    when(userAccountService.getCurrentAccount(10L))
        .thenReturn(accountResponse(10L, UserAccountRole.PHOTOGRAPHER, UserAccountStatus.ACTIVE));
    when(serviceOrderRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
    when(filmLabService.getLabForOrdering(20L))
        .thenReturn(new OrderingFilmLabResponse(20L, 30L, "Lab A", true, 0));
    when(userAccountService.getCurrentAccount(30L))
        .thenReturn(accountResponse(30L, UserAccountRole.FILM_LAB_OWNER, UserAccountStatus.ACTIVE));
    when(orderShipmentStatusReader.hasLostShipment(50L)).thenReturn(true);

    listener.onAccountUnlocked(new AccountUnlockedEvent(10L, 99L));

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.SUSPENDED);
    assertThat(order.getStatusBeforeSuspension()).isEqualTo(ServiceOrderStatus.AWAITING_FILM);
    verify(serviceOrderRepository, never()).saveAndFlush(any());
    verify(auditLogService, never()).recordSuccess(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("C1-02 unlock resumes SUSPENDED order when other party is active and no LOST shipment")
  void onAccountUnlocked_resumesWhenNoLostShipment() {
    ServiceOrder order = new ServiceOrder();
    ReflectionTestUtils.setField(order, "id", 51L);
    order.setOrderCode("ORD-51");
    order.setPhotographerAccountId(10L);
    order.setFilmLabId(20L);
    order.setStatus(ServiceOrderStatus.SUSPENDED);
    order.setStatusBeforeSuspension(ServiceOrderStatus.IN_PROCESSING);

    when(serviceOrderRepository.findIdsByPhotographerAccountIdAndStatusIn(
            10L, Set.of(ServiceOrderStatus.SUSPENDED)))
        .thenReturn(List.of(51L));
    when(userAccountService.getCurrentAccount(10L))
        .thenReturn(accountResponse(10L, UserAccountRole.PHOTOGRAPHER, UserAccountStatus.ACTIVE));
    when(serviceOrderRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(order));
    when(filmLabService.getLabForOrdering(20L))
        .thenReturn(new OrderingFilmLabResponse(20L, 30L, "Lab A", true, 0));
    when(userAccountService.getCurrentAccount(30L))
        .thenReturn(accountResponse(30L, UserAccountRole.FILM_LAB_OWNER, UserAccountStatus.ACTIVE));
    when(orderShipmentStatusReader.hasLostShipment(51L)).thenReturn(false);
    when(serviceOrderRepository.saveAndFlush(order)).thenReturn(order);

    listener.onAccountUnlocked(new AccountUnlockedEvent(10L, 99L));

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.IN_PROCESSING);
    assertThat(order.getStatusBeforeSuspension()).isNull();
    verify(serviceOrderRepository).saveAndFlush(order);
    verify(auditLogService).recordSuccess(any());
  }

  private UserAccountResponse accountResponse(
      Long id, UserAccountRole role, UserAccountStatus status) {
    Instant now = Instant.parse("2026-12-01T00:00:00Z");
    return new UserAccountResponse(
        id, "u" + id + "@example.com", "User " + id, null, role, status, now, now);
  }
}
