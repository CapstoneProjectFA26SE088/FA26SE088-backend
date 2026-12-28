package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.dto.payment.request.PhotographerTransactionType;
import java.time.Instant;

/** Một dòng giao dịch trong lịch sử giao dịch của Photographer (BE2-01, HD-04). */
public record PhotographerTransactionResponse(
    String id,
    Instant occurredAt,
    PhotographerTransactionType type,
    String direction,
    long amountVnd,
    String method,
    String status,
    TransactionReference reference,
    String description) {

  /** Đối tượng tham chiếu của giao dịch ({@code SERVICE_ORDER} hoặc {@code CONSIGNMENT_SALE}). */
  public record TransactionReference(String kind, Long id, String code) {}
}
