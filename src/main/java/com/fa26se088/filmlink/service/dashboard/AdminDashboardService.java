package com.fa26se088.filmlink.service.dashboard;

import com.fa26se088.filmlink.dto.dashboard.request.DashboardPeriodRequest;
import com.fa26se088.filmlink.dto.dashboard.response.AdminDashboardOverviewResponse;

/** UC56 (A5): số liệu trang tổng quan của Admin. Chỉ đọc. */
public interface AdminDashboardService {

  /**
   * KPI đơn hàng của kỳ {@code [from, to)}; mặc định 30 ngày gần nhất.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code VALIDATION_ERROR} (400) khi
   *     {@code from > to} hoặc kỳ dài hơn 366 ngày
   */
  AdminDashboardOverviewResponse getOverview(DashboardPeriodRequest request);
}
