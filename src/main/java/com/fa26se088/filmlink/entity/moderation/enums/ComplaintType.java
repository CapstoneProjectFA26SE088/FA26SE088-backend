package com.fa26se088.filmlink.entity.moderation.enums;

import java.util.EnumSet;
import java.util.Set;

/** Phân loại khiếu nại tiền và đơn hàng (UC51, khớp CHECK {@code ck_complaints_type}). */
public enum ComplaintType {
  REFUND_REQUEST,
  DAMAGED_FILM,
  PAYMENT_DISPUTE,
  ROLL_COUNT_DISPUTE,
  SCAN_QUALITY,
  LOST_IN_TRANSIT,
  ITEM_CONDITION,
  ITEM_LOST_OR_DAMAGED,
  COMMISSION_STATEMENT,
  OTHER;

  private static final Set<ComplaintType> SERVICE_ORDER_TYPES =
      EnumSet.of(
          REFUND_REQUEST,
          DAMAGED_FILM,
          PAYMENT_DISPUTE,
          ROLL_COUNT_DISPUTE,
          SCAN_QUALITY,
          LOST_IN_TRANSIT,
          OTHER);

  /** Chỉ 7 loại này được gửi từ API khiếu nại Service Order (POST /api/v1/complaints). */
  public boolean isAllowedForServiceOrder() {
    return SERVICE_ORDER_TYPES.contains(this);
  }
}
