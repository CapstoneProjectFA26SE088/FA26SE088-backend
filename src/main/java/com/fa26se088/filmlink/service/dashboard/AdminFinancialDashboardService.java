package com.fa26se088.filmlink.service.dashboard;

import com.fa26se088.filmlink.dto.dashboard.request.TrendGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialActionAlertsResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialSummaryResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialTrendPointResponse;
import com.fa26se088.filmlink.dto.dashboard.response.TopLabFinancialResponse;
import java.time.Instant;
import java.util.List;

/** Dịch vụ tổng hợp chỉ-đọc cho Dashboard tài chính và dòng tiền của Admin (UC56). */
public interface AdminFinancialDashboardService {

  /** Tổng hợp KPI dòng tiền, doanh thu hoa hồng, ký quỹ và lợi nhuận thực nhận trong kỳ. */
  FinancialSummaryResponse getSummary(Instant from, Instant to);

  /** Chuỗi thời gian theo ngày hoặc tháng cho biểu đồ dòng tiền và lợi nhuận. */
  List<FinancialTrendPointResponse> getTrends(
      Instant from, Instant to, TrendGranularity granularity);

  /** Top Film Lab theo GMV, hoa hồng đóng góp, giải ngân và công nợ chưa thanh toán. */
  List<TopLabFinancialResponse> getTopLabs(Instant from, Instant to, int limit);

  /** Các cảnh báo tác vụ dòng tiền khẩn cấp cần Admin xử lý ngay. */
  FinancialActionAlertsResponse getActionAlerts();
}
