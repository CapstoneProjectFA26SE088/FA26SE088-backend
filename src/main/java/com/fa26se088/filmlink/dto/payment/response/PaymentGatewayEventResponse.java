package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.PaymentGatewayEventType;
import java.time.Instant;

/** Bản ghi sự kiện callback gốc từ cổng thanh toán phục vụ Admin đối soát (append-only). */
public record PaymentGatewayEventResponse(
    Long id,
    String provider,
    PaymentGatewayEventType eventType,
    String transactionCode,
    Long paymentId,
    String gatewayTransactionNo,
    String responseCode,
    Long amountVnd,
    boolean signatureValid,
    String rawPayload,
    Instant receivedAt) {}
