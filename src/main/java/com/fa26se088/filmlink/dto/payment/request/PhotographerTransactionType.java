package com.fa26se088.filmlink.dto.payment.request;

/** Loại giao dịch hiển thị trong lịch sử giao dịch của Photographer (BE2-01, HD-04). */
public enum PhotographerTransactionType {
  ORDER_PAYMENT,
  ORDER_TOP_UP,
  ORDER_REFUND,
  CANCELLATION_FEE,
  SALE_PAYMENT,
  SALE_REFUND
}
