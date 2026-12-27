package com.fa26se088.filmlink.service.machine.impl;

import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.machine.ScheduleChangeRepository;
import com.fa26se088.filmlink.service.machine.event.PromisedDateChangedEvent;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * UC72: một đơn bị đổi lịch nhiều lần thì báo Admin để theo dõi lab.
 *
 * <p>Mỗi lượt đổi lịch ({@code schedule_changes}) đi kèm một {@link PromisedDateChangedEvent} do
 * {@code MachineServiceImpl} phát ngay sau khi lưu. Khi đơn vừa đạt đúng {@value #ALERT_AT}
 * lượt, mọi Admin {@code ACTIVE} nhận một thông báo; lượt thứ 4 trở đi không báo lại.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class RepeatedScheduleChangeNotifier {

  /** UC72: báo Admin ở lần đổi lịch thứ 3 của cùng một đơn. */
  static final long ALERT_AT = 3;

  private final ScheduleChangeRepository scheduleChangeRepository;
  private final ScheduleChangeReader scheduleChangeReader;
  private final ApplicationEventPublisher eventPublisher;

  @EventListener
  public void onPromisedDateChanged(PromisedDateChangedEvent event) {
    long changes = scheduleChangeRepository.countByServiceOrderId(event.serviceOrderId());
    if (changes != ALERT_AT) {
      return;
    }
    String orderCode =
        scheduleChangeReader
            .orderParties(event.serviceOrderId())
            .map(ScheduleChangeReader.OrderParties::orderCode)
            .orElse("#" + event.serviceOrderId());
    List<Long> admins = scheduleChangeReader.activeAdminIds();
    for (Long adminId : admins) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              adminId,
              NotificationType.ORDER_STATUS,
              "Đơn " + orderCode + " bị đổi lịch " + changes + " lần",
              "Đơn "
                  + orderCode
                  + " đã bị đổi ngày hẹn trả "
                  + changes
                  + " lần do sự cố máy tại lab. Vui lòng kiểm tra tình trạng máy và cách xử lý"
                  + " của lab.",
              null));
    }
    log.info(
        "UC72: đơn {} đổi lịch lần thứ {}, đã báo {} Admin",
        event.serviceOrderId(),
        changes,
        admins.size());
  }
}
