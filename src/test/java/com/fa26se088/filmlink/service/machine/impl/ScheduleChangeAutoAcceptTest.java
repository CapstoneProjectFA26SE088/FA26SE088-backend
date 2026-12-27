package com.fa26se088.filmlink.service.machine.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.machine.ScheduleChange;
import com.fa26se088.filmlink.entity.machine.enums.ScheduleChangeChoice;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.machine.MachineRepository;
import com.fa26se088.filmlink.repository.machine.ScheduleChangeRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.machine.event.ScheduleChangeCancelledEvent;
import com.fa26se088.filmlink.service.machine.impl.ScheduleChangeReader.OrderParties;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Instant;
import java.util.List;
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
import org.springframework.transaction.PlatformTransactionManager;

/** H02: job tự chấp nhận đổi lịch (BR-62) và huỷ sau khi tự chấp nhận (UH-53). */
@ExtendWith(MockitoExtension.class)
class ScheduleChangeAutoAcceptTest {

  @Mock private ScheduleChangeRepository scheduleChangeRepository;
  @Mock private ServiceOrderRepository serviceOrderRepository;
  @Mock private MachineRepository machineRepository;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private ScheduleChangeReader scheduleChangeReader;
  @Mock private PlatformTransactionManager transactionManager;

  private ScheduleChangeServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new ScheduleChangeServiceImpl(
            scheduleChangeRepository,
            serviceOrderRepository,
            machineRepository,
            auditLogService,
            eventPublisher,
            scheduleChangeReader,
            transactionManager);
  }

  @Test
  @DisplayName("BR-62: lượt quá hạn → ghi WAIT, audit SCHEDULE_CHANGE_AUTO_ACCEPTED, báo khách và lab")
  void autoAcceptOverdue_marksWaitAuditsAndNotifies() {
    ScheduleChange change = autoWaitChange(30L, 300L);
    when(scheduleChangeRepository.findOverdueUnansweredIds(any(), any())).thenReturn(List.of(30L));
    when(scheduleChangeRepository.markAutoWaitIfStillOverdue(eq(30L), any())).thenReturn(1);
    when(scheduleChangeRepository.findById(30L)).thenReturn(Optional.of(change));
    when(scheduleChangeReader.orderParties(300L))
        .thenReturn(Optional.of(new OrderParties("SO261226AAAAAA", 7L, 9L)));

    assertThat(service.autoAcceptOverdue()).isEqualTo(1);

    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    assertThat(audit.getValue().action()).isEqualTo(AuditAction.SCHEDULE_CHANGE_AUTO_ACCEPTED);
    assertThat(audit.getValue().targetId()).isEqualTo(30L);
    assertThat(audit.getValue().after())
        .containsEntry("autoAccepted", true)
        .containsEntry("customerChoice", "WAIT");

    ArgumentCaptor<NotificationEvent> events = ArgumentCaptor.forClass(NotificationEvent.class);
    verify(eventPublisher, times(2)).publishEvent(events.capture());
    assertThat(events.getAllValues())
        .extracting(NotificationEvent::accountId)
        .containsExactly(7L, 9L);
    assertThat(events.getAllValues().getFirst().body()).startsWith("Lịch mới đã được tự chấp nhận");
  }

  @Test
  @DisplayName("BR-62: lượt đã được trả lời / đã ghi trước đó (UPDATE 0 dòng) → không audit, không báo")
  void autoAcceptOverdue_noLongerOverdue_skips() {
    when(scheduleChangeRepository.findOverdueUnansweredIds(any(), any())).thenReturn(List.of(31L));
    when(scheduleChangeRepository.markAutoWaitIfStillOverdue(eq(31L), any())).thenReturn(0);

    assertThat(service.autoAcceptOverdue()).isZero();

    verify(auditLogService, never()).recordSuccess(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("UH-53: tự chấp nhận rồi chọn CANCEL khi chưa tráng → CANCEL, phát ScheduleChangeCancelledEvent")
  void answerCancel_afterAutoAccept_beforeDeveloping_cancels() {
    ScheduleChange change = autoWaitChange(32L, 302L);
    when(scheduleChangeRepository.findByIdAndServiceOrderId(32L, 302L))
        .thenReturn(Optional.of(change));
    when(scheduleChangeReader.autoAccepted(32L)).thenReturn(true);
    when(scheduleChangeReader.developingStarted(302L)).thenReturn(false);
    when(scheduleChangeRepository.saveAndFlush(any(ScheduleChange.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    service.answer(32L, 302L, "CANCEL", "Không chờ nữa");

    assertThat(change.getCustomerChoice()).isEqualTo(ScheduleChangeChoice.CANCEL);
    assertThat(change.getCustomerNote()).isEqualTo("Không chờ nữa");
    verify(eventPublisher).publishEvent(new ScheduleChangeCancelledEvent(302L, 32L));
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    assertThat(audit.getValue().before()).containsEntry("customerChoice", "WAIT");
  }

  @Test
  @DisplayName("UH-53: tự chấp nhận rồi chọn CANCEL khi lab đã tráng → 409 SCHEDULE_CHANGE_RESPONSE_CLOSED")
  void answerCancel_afterAutoAccept_afterDeveloping_closed() {
    ScheduleChange change = autoWaitChange(33L, 303L);
    when(scheduleChangeRepository.findByIdAndServiceOrderId(33L, 303L))
        .thenReturn(Optional.of(change));
    when(scheduleChangeReader.autoAccepted(33L)).thenReturn(true);
    when(scheduleChangeReader.developingStarted(303L)).thenReturn(true);

    assertThatThrownBy(() -> service.answer(33L, 303L, "CANCEL", null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.SCHEDULE_CHANGE_RESPONSE_CLOSED));

    assertThat(change.getCustomerChoice()).isEqualTo(ScheduleChangeChoice.WAIT);
    verify(scheduleChangeRepository, never()).saveAndFlush(any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  @Test
  @DisplayName("UH-53: khách tự chọn WAIT (không phải hệ thống) rồi chọn CANCEL → 409 ORDER_STATUS_CONFLICT")
  void answerCancel_afterManualWait_conflict() {
    ScheduleChange change = autoWaitChange(34L, 304L);
    when(scheduleChangeRepository.findByIdAndServiceOrderId(34L, 304L))
        .thenReturn(Optional.of(change));
    when(scheduleChangeReader.autoAccepted(34L)).thenReturn(false);

    assertThatThrownBy(() -> service.answer(34L, 304L, "CANCEL", null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT));
    verify(scheduleChangeRepository, never()).saveAndFlush(any());
  }

  /** Lượt đổi lịch đã mang WAIT (do job hoặc do khách). */
  private static ScheduleChange autoWaitChange(Long changeId, Long orderId) {
    ScheduleChange change = new ScheduleChange();
    ReflectionTestUtils.setField(change, "id", changeId);
    change.setServiceOrderId(orderId);
    change.setMachineIncidentId(88L);
    change.setOldPromisedAt(Instant.parse("2026-12-19T05:00:00Z"));
    change.setNewPromisedAt(Instant.parse("2026-12-29T05:00:00Z"));
    change.setRequiresResponse(true);
    change.setResponseDueAt(Instant.parse("2026-12-21T05:00:00Z"));
    change.setCustomerChoice(ScheduleChangeChoice.WAIT);
    change.setRespondedAt(Instant.parse("2026-12-21T05:10:00Z"));
    return change;
  }
}
