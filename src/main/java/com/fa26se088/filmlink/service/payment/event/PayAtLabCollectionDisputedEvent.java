package com.fa26se088.filmlink.service.payment.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Sự kiện Photographer khiếu nại khoản thu tiền tại lab ({@code PAY_AT_LAB}, UC31).
 *
 * <p>Domain {@code payment} (tầng 2) phát trong cùng transaction khi chuyển trạng thái xác nhận
 * sang {@code DISPUTED}. Domain {@code moderation} (tầng 4, P03) lắng nghe với {@code
 * @Transactional(propagation = MANDATORY)} để tạo hoặc gộp khiếu nại {@code PAYMENT_DISPUTE}.
 *
 * @param paymentId id bản ghi payment PAY_AT_LAB bị khiếu nại
 * @param serviceOrderId id đơn dịch vụ liên quan
 * @param photographerAccountId id tài khoản Photographer khiếu nại
 * @param reason lý do khiếu nại (20..2000 ký tự)
 * @param disputedAt thời điểm khiếu nại (UTC)
 */
public record PayAtLabCollectionDisputedEvent(
    Long paymentId,
    Long serviceOrderId,
    Long photographerAccountId,
    String reason,
    Instant disputedAt) {

  public PayAtLabCollectionDisputedEvent {
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(serviceOrderId, "serviceOrderId");
    Objects.requireNonNull(photographerAccountId, "photographerAccountId");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(disputedAt, "disputedAt");
  }
}
