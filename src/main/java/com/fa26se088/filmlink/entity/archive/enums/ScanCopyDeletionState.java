package com.fa26se088.filmlink.entity.archive.enums;

/** UC75: bộ lọc nghĩa vụ xoá bản sao scan. Không lưu DB, suy từ hạn và thời điểm xác nhận. */
public enum ScanCopyDeletionState {
  /** Đã tới hạn, chưa xác nhận, trễ chưa quá 7 ngày. */
  DUE,

  /** Chưa xác nhận sau hạn 7 ngày, đã bị gắn cờ cho Admin. */
  OVERDUE,

  /** Đã xác nhận xoá. */
  CONFIRMED,

  /** Mọi đơn, kể cả đơn chưa tới hạn. */
  ALL
}
