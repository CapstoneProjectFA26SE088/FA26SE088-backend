package com.fa26se088.filmlink.dto.payment.response;

import java.time.LocalDate;

/**
 * Tổng hợp dòng tiền của Photographer theo khoảng thời gian (BE2-01, HD-04). {@code
 * totalCancellationFeesVnd} là chỉ số phân tích tham khảo, không cộng chồng lên {@code
 * totalPaidVnd}.
 */
public record PhotographerTransactionSummaryResponse(
    LocalDate from,
    LocalDate to,
    long totalPaidVnd,
    long totalRefundedVnd,
    long totalCancellationFeesVnd) {}
