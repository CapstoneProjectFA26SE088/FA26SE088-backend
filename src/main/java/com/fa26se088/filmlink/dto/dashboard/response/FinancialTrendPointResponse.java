package com.fa26se088.filmlink.dto.dashboard.response;

import java.time.LocalDate;

/** Một điểm dữ liệu theo ngày hoặc tháng cho biểu đồ xu hướng dòng tiền & lợi nhuận (UC56). */
public record FinancialTrendPointResponse(
    LocalDate bucketDate,
    long gmvVnd,
    long realizedCommissionVnd,
    long collectedDebtVnd,
    long cancellationFeeVnd,
    long payoutPaidVnd,
    long refundOutVnd,
    long netProfitVnd) {}
