package com.fa26se088.filmlink.service.machine;

/** Nhắc đơn quá hạn và đơn có nguy cơ trễ ngày hẹn trả (UH-14). */
public interface OrderDeadlineAlertService {

  /**
   * Quét một lượt và gửi nhắc:
   *
   * <ul>
   *   <li>{@code AT_RISK}: nhắc chủ lab một lần cho mỗi đơn.
   *   <li>{@code OVERDUE}: lần đầu nhắc chủ lab và báo mọi Admin đang hoạt động; các ngày sau nhắc
   *       chủ lab mỗi ngày một lần, tối đa 3 lần tính cả lần đầu.
   * </ul>
   *
   * <p>Chạy lại trong cùng ngày không gửi trùng. Mỗi lần chạy ghi đúng một audit tóm tắt {@code
   * ORDER_DEADLINE_ALERTS_SENT}.
   *
   * @return số đơn vừa được nhắc
   */
  int sendDueAlerts();
}
