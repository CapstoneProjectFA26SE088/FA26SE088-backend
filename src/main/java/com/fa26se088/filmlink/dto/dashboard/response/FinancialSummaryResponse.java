package com.fa26se088.filmlink.dto.dashboard.response;

import java.time.Instant;

/**
 * Tổng hợp KPI dòng tiền, doanh thu hoa hồng, ký quỹ (Escrow) và lợi nhuận thực nhận của nền tảng
 * theo khoảng thời gian (UC56).
 */
public record FinancialSummaryResponse(
    Instant from,
    Instant to,
    long closedOrderGmvVnd,
    long completedSaleGmvVnd,
    long totalGmvVnd,
    long deductedOrderCommissionVnd,
    long deductedSaleCommissionVnd,
    long billedDebtCommissionVnd,
    long collectedDebtCommissionVnd,
    long uncollectedDebtReceivableVnd,
    long retainedCancellationFeeVnd,
    long cancellationFeePayoutVnd,
    long netRealizedProfitVnd,
    long gatewayCashInVnd,
    long debtTransferCashInVnd,
    long refundCashOutVnd,
    long paidPayoutCashOutVnd,
    long escrowCashBalanceVnd,
    long pendingPayoutLiabilityVnd,
    long unbatchedEscrowHoldLiabilityVnd,
    long awaitingManualRefundLiabilityVnd) {}
