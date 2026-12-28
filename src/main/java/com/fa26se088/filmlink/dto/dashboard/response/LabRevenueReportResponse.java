package com.fa26se088.filmlink.dto.dashboard.response;

import java.time.LocalDate;
import java.util.List;

/** Báo cáo doanh thu, hoa hồng, giải ngân và công nợ của Film Lab (UC15, SCR-46, BR-10, BR-20). */
public record LabRevenueReportResponse(
    LocalDate from,
    LocalDate to,
    Totals totals,
    List<PaymentMethodBreakdown> byPaymentMethod,
    List<ServiceTypeBreakdown> byServiceType,
    List<SeriesPoint> series,
    List<DebtPeriodSummary> debtByBillingPeriod) {

  /** Tổng hợp các chỉ số tài chính trong kỳ báo cáo. */
  public record Totals(
      long closedOrders,
      long serviceValueVnd,
      long commissionVnd,
      long netRevenueVnd,
      long cancellationFeeVnd,
      long payoutsReceivedVnd,
      long outstandingDebtVnd) {}

  /** Phân rã doanh thu theo phương thức thanh toán. */
  public record PaymentMethodBreakdown(
      String paymentMethod, long closedOrders, long serviceValueVnd, long commissionVnd) {}

  /** Phân rã doanh thu theo loại dịch vụ. */
  public record ServiceTypeBreakdown(
      long serviceTypeId, String name, long closedOrders, long serviceValueVnd) {}

  /** Một điểm dữ liệu trong chuỗi thời gian doanh thu (đã lấp 0 cho các kỳ rỗng). */
  public record SeriesPoint(LocalDate periodStart, long closedOrders, long serviceValueVnd) {}

  /** Tóm tắt công nợ hoa hồng chưa thanh toán theo kỳ đối soát tháng. */
  public record DebtPeriodSummary(
      String period, long amountVnd, LocalDate dueAt, String status) {}
}
