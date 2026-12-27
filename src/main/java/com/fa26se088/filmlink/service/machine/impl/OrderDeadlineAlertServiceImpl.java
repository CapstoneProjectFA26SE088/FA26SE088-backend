package com.fa26se088.filmlink.service.machine.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.machine.OrderDeadlineAlertRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.machine.OrderDeadlineAlertService;
import com.fa26se088.filmlink.service.machine.impl.OrderDeadlineReader.DeadlineOrder;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderDeadlineAlertServiceImpl implements OrderDeadlineAlertService {

  /** UH-14: số lần nhắc lab tối đa cho một đơn quá hạn, tính cả lần đầu. */
  static final int MAX_OVERDUE_ALERTS = 3;

  /** CR-04: ngày nhắc và ngày hẹn trong thông báo tính theo giờ Việt Nam. */
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VIETNAM);

  private final OrderDeadlineReader orderDeadlineReader;
  private final OrderDeadlineAlertRepository orderDeadlineAlertRepository;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  @Override
  public int sendDueAlerts() {
    Instant now = clock.instant();
    Instant startOfDay = now.atZone(VIETNAM).toLocalDate().atStartOfDay(VIETNAM).toInstant();

    List<DeadlineOrder> atRisk = orderDeadlineReader.findAtRisk(now);
    List<DeadlineOrder> overdue = orderDeadlineReader.findOverdue(now);
    List<Long> adminIds = overdue.isEmpty() ? List.of() : orderDeadlineReader.findActiveAdminIds();

    int atRiskReminded = alertEach(atRisk, order -> alertAtRisk(order, now));
    int firstOverdue = alertEach(overdue, order -> alertFirstOverdue(order, now, adminIds));
    int repeatedOverdue = alertEach(overdue, order -> alertOverdueAgain(order, now, startOfDay));

    Map<String, Object> after = new LinkedHashMap<>();
    after.put("atRiskOrders", atRisk.size());
    after.put("overdueOrders", overdue.size());
    after.put("atRiskReminded", atRiskReminded);
    after.put("overdueReminded", firstOverdue + repeatedOverdue);
    after.put("adminFlagged", firstOverdue);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.ORDER_DEADLINE_ALERTS_SENT,
            AuditTargetType.SERVICE_ORDER,
            null,
            null,
            null,
            after));
    return atRiskReminded + firstOverdue + repeatedOverdue;
  }

  /** Mỗi đơn một transaction; đơn lỗi thì log và nhắc tiếp các đơn còn lại. */
  private int alertEach(List<DeadlineOrder> orders, Predicate<DeadlineOrder> alert) {
    int alerted = 0;
    for (DeadlineOrder order : orders) {
      try {
        if (Boolean.TRUE.equals(transactionTemplate.execute(status -> alert.test(order)))) {
          alerted++;
        }
      } catch (RuntimeException ex) {
        log.warn("Could not send deadline alert for service order {}", order.orderId(), ex);
      }
    }
    return alerted;
  }

  private boolean alertAtRisk(DeadlineOrder order, Instant now) {
    if (orderDeadlineAlertRepository.insertAtRiskIfAbsent(order.orderId(), now) == 0) {
      return false;
    }
    String body =
        "Đơn "
            + order.orderCode()
            + " có ngày hẹn trả "
            + TIME.format(order.promisedReturnAt())
            + ", còn "
            + hours(Duration.between(now, order.promisedReturnAt()))
            + " và có nguy cơ trễ hẹn.";
    if (order.allocatedAfterPromise()) {
      body += " Đơn có phần việc được xếp máy sau ngày hẹn trả.";
    }
    notifyLab(
        order,
        "Đơn " + order.orderCode() + " có nguy cơ trễ hẹn",
        body + " Vui lòng ưu tiên xử lý.");
    return true;
  }

  private boolean alertFirstOverdue(DeadlineOrder order, Instant now, List<Long> adminIds) {
    if (orderDeadlineAlertRepository.insertOverdueIfAbsent(order.orderId(), now) == 0) {
      return false;
    }
    notifyLabOverdue(order, now);
    for (Long adminId : adminIds) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              adminId,
              NotificationType.ORDER_STATUS,
              "Đơn " + order.orderCode() + " quá ngày hẹn trả",
              overdueSummary(order, now) + " Vui lòng theo dõi tiến độ xử lý của lab.",
              "/admin/orders/" + order.orderId()));
    }
    return true;
  }

  /** Đơn vừa nhắc lần đầu ở lượt chạy này có {@code last_alerted_at} hôm nay nên không khớp. */
  private boolean alertOverdueAgain(DeadlineOrder order, Instant now, Instant startOfDay) {
    if (orderDeadlineAlertRepository.markOverdueRepeated(
            order.orderId(), now, startOfDay, MAX_OVERDUE_ALERTS)
        == 0) {
      return false;
    }
    notifyLabOverdue(order, now);
    return true;
  }

  private void notifyLabOverdue(DeadlineOrder order, Instant now) {
    notifyLab(
        order,
        "Đơn " + order.orderCode() + " đã quá ngày hẹn trả",
        overdueSummary(order, now) + " Vui lòng xử lý sớm để trả phim cho khách.");
  }

  /** Gửi sau khi transaction của đơn commit. */
  private void notifyLab(DeadlineOrder order, String title, String body) {
    eventPublisher.publishEvent(
        new NotificationEvent(
            order.labOwnerAccountId(),
            NotificationType.ORDER_STATUS,
            title,
            body,
            "/lab/orders/" + order.orderId()));
  }

  private static String overdueSummary(DeadlineOrder order, Instant now) {
    return "Đơn "
        + order.orderCode()
        + " có ngày hẹn trả "
        + TIME.format(order.promisedReturnAt())
        + ", đã trễ "
        + hours(Duration.between(order.promisedReturnAt(), now))
        + ".";
  }

  private static String hours(Duration duration) {
    long hours = duration.toHours();
    return hours < 1 ? "dưới 1 giờ" : hours + " giờ";
  }
}
