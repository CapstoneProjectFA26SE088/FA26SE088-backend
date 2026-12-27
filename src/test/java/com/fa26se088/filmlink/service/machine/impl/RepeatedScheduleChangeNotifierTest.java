package com.fa26se088.filmlink.service.machine.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.machine.ScheduleChangeRepository;
import com.fa26se088.filmlink.service.machine.event.PromisedDateChangedEvent;
import com.fa26se088.filmlink.service.machine.impl.ScheduleChangeReader.OrderParties;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/** UC72: báo Admin khi một đơn bị đổi lịch lần thứ 3. */
@ExtendWith(MockitoExtension.class)
class RepeatedScheduleChangeNotifierTest {

  private static final PromisedDateChangedEvent EVENT =
      new PromisedDateChangedEvent(
          500L,
          77L,
          Instant.parse("2026-12-20T05:00:00Z"),
          Instant.parse("2026-12-24T05:00:00Z"),
          false);

  @Mock private ScheduleChangeRepository scheduleChangeRepository;
  @Mock private ScheduleChangeReader scheduleChangeReader;
  @Mock private ApplicationEventPublisher eventPublisher;

  @InjectMocks private RepeatedScheduleChangeNotifier notifier;

  @Test
  @DisplayName("UC72: lần đổi lịch thứ 3 → báo mọi Admin ACTIVE")
  void thirdChange_notifiesEveryActiveAdmin() {
    when(scheduleChangeRepository.countByServiceOrderId(500L)).thenReturn(3L);
    when(scheduleChangeReader.orderParties(500L))
        .thenReturn(Optional.of(new OrderParties("SO261226BBBBBB", 7L, 9L)));
    when(scheduleChangeReader.activeAdminIds()).thenReturn(List.of(1L, 2L));

    notifier.onPromisedDateChanged(EVENT);

    ArgumentCaptor<NotificationEvent> events = ArgumentCaptor.forClass(NotificationEvent.class);
    verify(eventPublisher, times(2)).publishEvent(events.capture());
    assertThat(events.getAllValues()).extracting(NotificationEvent::accountId).containsExactly(1L, 2L);
    assertThat(events.getAllValues())
        .allSatisfy(
            e -> {
              assertThat(e.type()).isEqualTo(NotificationType.ORDER_STATUS);
              assertThat(e.title()).isEqualTo("Đơn SO261226BBBBBB bị đổi lịch 3 lần");
            });
  }

  @ParameterizedTest(name = "lần đổi lịch thứ {0}")
  @ValueSource(longs = {1, 2, 4, 5})
  @DisplayName("UC72: lần 1, 2 chưa báo; lần 4 trở đi không báo lại")
  void otherCounts_doNotNotify(long count) {
    when(scheduleChangeRepository.countByServiceOrderId(500L)).thenReturn(count);

    notifier.onPromisedDateChanged(EVENT);

    verify(eventPublisher, never()).publishEvent(any());
    verify(scheduleChangeReader, never()).activeAdminIds();
  }
}
