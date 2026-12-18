package com.fa26se088.filmlink.controller.dashboard;

import com.fa26se088.filmlink.dto.dashboard.request.TrendGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialActionAlertsResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialSummaryResponse;
import com.fa26se088.filmlink.dto.dashboard.response.FinancialTrendPointResponse;
import com.fa26se088.filmlink.dto.dashboard.response.TopLabFinancialResponse;
import com.fa26se088.filmlink.service.dashboard.AdminFinancialDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dashboard chỉ-đọc tổng hợp dòng tiền, ký quỹ, hoa hồng và lợi nhuận nền tảng cho Admin (UC56). */
@RestController
@RequestMapping("/api/v1/admin/dashboard/finance")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Financial Dashboard (Admin)",
    description = "Tổng hợp KPI dòng tiền, ký quỹ, hoa hồng và lợi nhuận nền tảng (UC56)")
public class AdminFinancialDashboardController {

  private final AdminFinancialDashboardService dashboardService;

  @GetMapping("/summary")
  @Operation(
      summary = "[Admin] KPI tổng hợp GMV, hoa hồng, phí huỷ, ký quỹ (Escrow) và lợi nhuận thực nhận (UC56)")
  public FinancialSummaryResponse getSummary(
      @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
    return dashboardService.getSummary(from, to);
  }

  @GetMapping("/trends")
  @Operation(
      summary = "[Admin] Chuỗi thời gian theo ngày (DAY) hoặc tháng (MONTH) cho biểu đồ dòng tiền & lợi nhuận")
  public List<FinancialTrendPointResponse> getTrends(
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @RequestParam(defaultValue = "DAY") TrendGranularity granularity) {
    return dashboardService.getTrends(from, to, granularity);
  }

  @GetMapping("/top-labs")
  @Operation(
      summary = "[Admin] Top Film Lab theo GMV, hoa hồng đóng góp, giải ngân và công nợ chưa trả")
  public List<TopLabFinancialResponse> getTopLabs(
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
    return dashboardService.getTopLabs(from, to, limit);
  }

  @GetMapping("/alerts")
  @Operation(
      summary = "[Admin] Bộ đếm cảnh báo tác vụ dòng tiền khẩn cấp (hoàn tiền thủ công, payout, nợ quá hạn, chế tài)")
  public FinancialActionAlertsResponse getActionAlerts() {
    return dashboardService.getActionAlerts();
  }
}
