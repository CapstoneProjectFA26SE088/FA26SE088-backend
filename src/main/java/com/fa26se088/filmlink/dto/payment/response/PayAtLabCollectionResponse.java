package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import java.time.Instant;

/** UC31: thông tin bản ghi thu tiền tại lab (PAY_AT_LAB) mới nhất của một Service Order. */
public record PayAtLabCollectionResponse(
    Long paymentId,
    Long amountVnd,
    Instant collectedAt,
    PaymentConfirmationStatus confirmationStatus,
    Instant confirmationDueAt,
    Instant confirmedAt) {}
