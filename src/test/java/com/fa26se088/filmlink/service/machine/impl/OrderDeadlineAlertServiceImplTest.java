package com.fa26se088.filmlink.service.machine.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.repository.machine.OrderDeadlineAlertRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.machine.impl.OrderDeadlineReader.DeadlineOrder;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** H03, UH-14: nội dung nhắc, mốc ngày theo giờ Việt Nam và audit tóm tắt. */
@ExtendWith(MockitoExtension.class)
class OrderDeadlineAlertServiceImplTest {

  /** 01:00 ngày 27/12 giờ Việt Nam, theo UTC vẫn là ngày 26/12. */
  private static final Instant NOW = Instant.parse("2026-12-26T18:00:00Z");

  private static final Instant START_OF_VIETNAM_DAY = Instant.parse("2026-12-26T17:00:00Z");

  @Mock private OrderDeadlineReader reader;
  @Mock private OrderDeadlineAlertRepository repository;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private OrderDeadlineAlertServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new OrderDeadlineAlertServiceImpl(
            reader,
            repository,
            auditLogService,
            eventPublisher,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("UH-14: quá hạn lần đầu → nhắc lab, báo từng Admin; có mã đơn, ngày hẹn, số giờ trễ")
  void firstOverdue_notifiesLabAndEveryAdmin() {
    when(reader.findOverdue(NOW)).thenReturn(List.of(order(1L, "2026-12-26T07:30:00Z")));
    when(reader.findActiveAdminIds()).thenReturn(List.of(91L, 92L));
    when(repository.insertOverdueIfAbsent(1L, NOW)).thenReturn(1);

    assertThat(service.sendDueAlerts()).isEqualTo(1);

    List<NotificationEvent> events = publishedEvents(3);
    assertThat(events).extracting(NotificationEvent::accountId).containsExactly(7L, 91L, 92L);
    assertThat(events)
        .allSatisfy(
            event ->
                assertThat(event.body())
                    .startsWith("Đơn SO1 có ngày hẹn trả 14:30 26/12/2026, đã trễ 10 giờ."));
  }

  @Test
  @DisplayName("UH-14: nhắc lại đơn quá hạn → mốc ngày theo giờ Việt Nam, tối đa 3 lần, không báo Admin")
  void repeatedOverdue_usesVietnamDayAndSkipsAdmins() {
    when(reader.findOverdue(NOW)).thenReturn(List.of(order(1L, "2026-12-26T17:30:00Z")));
    when(reader.findActiveAdminIds()).thenReturn(List.of(91L));
    when(repository.insertOverdueIfAbsent(1L, NOW)).thenReturn(0);
    when(repository.markOverdueRepeated(1L, NOW, START_OF_VIETNAM_DAY, 3)).thenReturn(1);

    assertThat(service.sendDueAlerts()).isEqualTo(1);

    List<NotificationEvent> events = publishedEvents(1);
    assertThat(events.getFirst().accountId()).isEqualTo(7L);
    assertThat(events.getFirst().body()).contains("đã trễ dưới 1 giờ");
  }

  @Test
  @DisplayName("UH-14: một đơn lỗi → vẫn nhắc đơn còn lại và vẫn ghi audit tóm tắt")
  void oneOrderFails_othersAreStillReminded() {
    when(reader.findAtRisk(NOW))
        .thenReturn(List.of(order(1L, "2026-12-27T08:00:00Z"), order(2L, "2026-12-27T09:00:00Z")));
    when(repository.insertAtRiskIfAbsent(1L, NOW)).thenThrow(new IllegalStateException("boom"));
    when(repository.insertAtRiskIfAbsent(2L, NOW)).thenReturn(1);

    assertThat(service.sendDueAlerts()).isEqualTo(1);

    assertThat(publishedEvents(1).getFirst().body())
        .isEqualTo(
            "Đơn SO2 có ngày hẹn trả 16:00 27/12/2026, còn 15 giờ và có nguy cơ trễ hẹn."
                + " Vui lòng ưu tiên xử lý.");
    AuditEntry audit = audit();
    assertThat(audit.after())
        .containsEntry("atRiskOrders", 2)
        .containsEntry("atRiskReminded", 1)
        .containsEntry("overdueOrders", 0);
  }

  @Test
  @DisplayName("UH-14: không có đơn nào → không gửi gì, vẫn ghi một audit tóm tắt")
  void nothingDue_writesSummaryOnly() {
    assertThat(service.sendDueAlerts()).isZero();

    verify(eventPublisher, never()).publishEvent(any());
    AuditEntry audit = audit();
    assertThat(audit.action()).isEqualTo(AuditAction.ORDER_DEADLINE_ALERTS_SENT);
    assertThat(audit.targetId()).isNull();
  }

  private List<NotificationEvent> publishedEvents(int count) {
    ArgumentCaptor<NotificationEvent> events = ArgumentCaptor.forClass(NotificationEvent.class);
    verify(eventPublisher, times(count)).publishEvent(events.capture());
    return events.getAllValues();
  }

  private AuditEntry audit() {
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    return audit.getValue();
  }

  private static DeadlineOrder order(Long id, String promisedAt) {
    return new DeadlineOrder(id, "SO" + id, Instant.parse(promisedAt), 7L, false);
  }
}
