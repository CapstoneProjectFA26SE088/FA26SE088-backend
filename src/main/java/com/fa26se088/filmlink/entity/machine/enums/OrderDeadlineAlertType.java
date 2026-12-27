package com.fa26se088.filmlink.entity.machine.enums;

/** Loại nhắc hạn trả đơn (UH-14, bảng {@code order_deadline_alerts.alert_type}). */
public enum OrderDeadlineAlertType {
  /** Đơn chưa quá ngày hẹn trả nhưng có nguy cơ trễ. */
  AT_RISK,
  /** Đơn đã quá ngày hẹn trả mà chưa xong. */
  OVERDUE
}
