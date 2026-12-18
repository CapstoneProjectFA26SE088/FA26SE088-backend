package com.fa26se088.filmlink.dto.dashboard.response;

/** Bảng xếp hạng hiệu suất tài chính theo từng Film Lab (UC56). */
public record TopLabFinancialResponse(
    Long filmLabId,
    String labName,
    long closedOrderCount,
    long completedSaleCount,
    long gmvVnd,
    long commissionGeneratedVnd,
    long payoutPaidVnd,
    long unpaidDebtVnd) {}
