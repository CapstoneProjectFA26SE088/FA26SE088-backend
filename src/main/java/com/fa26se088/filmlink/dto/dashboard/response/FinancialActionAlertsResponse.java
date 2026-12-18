package com.fa26se088.filmlink.dto.dashboard.response;

/** Bộ đếm cảnh báo vận hành dòng tiền cần Admin xử lý ngay trên Dashboard (UC56). */
public record FinancialActionAlertsResponse(
    long awaitingManualRefundCount,
    long awaitingManualRefundVnd,
    long pendingPayoutCount,
    long pendingPayoutVnd,
    long failedPayoutCount,
    long pendingDebtReportCount,
    long overdueDebtCount,
    long overdueDebtVnd,
    long sanctionedLabCount) {}
