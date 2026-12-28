package com.fa26se088.filmlink.service.marketplace;

/**
 * Non-Screen #28, UH-47: nhắc người mua đã thanh toán ONLINE nhưng chưa đến nhận thiết bị ký gửi
 * tại Lab (ngày 7, ngày 12) và cảnh báo Admin 1 lần ở ngày 14.
 */
public interface ConsignmentCollectionReminderService {

  /** Xử lý các giao dịch ký gửi chưa nhận hàng đủ điều kiện; trả về số lượt nhắc/cảnh báo đã gửi. */
  int processUncollectedReminders();
}
