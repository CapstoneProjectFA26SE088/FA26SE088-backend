package com.fa26se088.filmlink.service.marketplace.event;

import java.util.Objects;

/**
 * Sự kiện yêu cầu trả hàng ký gửi bị Film Lab từ chối và leo thang thành khiếu nại (UC66, BR-47).
 *
 * <p>Domain {@code marketplace} (tầng 3) phát trong transaction khi chuyển yêu cầu trả hàng sang
 * {@code ESCALATED}. Domain {@code moderation} (tầng 4, P03) lắng nghe để tạo khiếu nại {@code
 * ITEM_CONDITION} gắn với {@code consignment_sale_id}.
 *
 * @param returnRequestId id yêu cầu trả hàng ký gửi
 * @param consignmentSaleId id giao dịch mua bán ký gửi
 * @param buyerAccountId id tài khoản người mua
 * @param labOwnerAccountId id tài khoản chủ lab ký gửi
 * @param reason lý do trả hàng của người mua
 * @param labNote ghi chú từ chối của lab
 */
public record ConsignmentReturnEscalatedEvent(
    Long returnRequestId,
    Long consignmentSaleId,
    Long buyerAccountId,
    Long labOwnerAccountId,
    String reason,
    String labNote) {

  public ConsignmentReturnEscalatedEvent {
    Objects.requireNonNull(returnRequestId, "returnRequestId");
    Objects.requireNonNull(consignmentSaleId, "consignmentSaleId");
    Objects.requireNonNull(buyerAccountId, "buyerAccountId");
    Objects.requireNonNull(labOwnerAccountId, "labOwnerAccountId");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(labNote, "labNote");
  }
}
