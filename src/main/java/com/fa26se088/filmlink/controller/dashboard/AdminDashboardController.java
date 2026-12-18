package com.fa26se088.filmlink.controller.dashboard;

import com.fa26se088.filmlink.dto.dashboard.request.DashboardPeriodRequest;
import com.fa26se088.filmlink.dto.dashboard.response.AdminDashboardOverviewResponse;
import com.fa26se088.filmlink.service.dashboard.AdminDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC56 (A5): số liệu trang tổng quan của Admin. */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Dashboard (Admin)", description = "Số liệu tổng quan cho Admin (UC56)")
public class AdminDashboardController {

  private static final String OVERVIEW_EXAMPLE =
      """
      {
        "from": "2026-11-17T00:00:00Z",
        "to": "2026-12-17T00:00:00Z",
        "orders": {
          "byStatus": {
            "AWAITING_PAYMENT": 3,
            "AWAITING_LAB_CONFIRMATION": 2,
            "AWAITING_FILM": 4,
            "AWAITING_MACHINE_ASSIGNMENT": 1,
            "IN_PROCESSING": 7,
            "AWAITING_TOP_UP": 0,
            "READY_FOR_HANDOVER": 2,
            "DELIVERED": 1,
            "CLOSED": 58,
            "CANCELLED": 9,
            "SUSPENDED": 0
          },
          "createdInPeriod": 42,
          "closedInPeriod": 30,
          "cancelledInPeriod": {
            "total": 5,
            "byLabRejection": 2,
            "byCustomer": 2,
            "bySystem": 1
          },
          "overdueNow": 1,
          "onTimeRate": 0.93,
          "averageTurnaroundHours": 61.5,
          "labsOverdueScanDeletion": 0,
          "topLabs": [{ "labId": 3, "name": "Lab Sài Gòn", "closedOrders": 12 }]
        },
        "generatedAt": "2026-12-17T00:00:00Z"
      }
      """;

  private final AdminDashboardService adminDashboardService;

  @GetMapping("/overview")
  @Operation(
      summary = "[Admin] KPI đơn hàng toàn sàn cho trang tổng quan",
      description =
          "UC56, A5. Chỉ đọc, không có số tiền. Kỳ lấy from ≤ t < to, ISO-8601 có múi giờ; mặc định"
              + " 30 ngày gần nhất, tối đa 366 ngày; sai → 400 VALIDATION_ERROR. byStatus và"
              + " overdueNow là số hiện tại, không theo kỳ. onTimeRate (BR-43) 0..1, null khi dưới"
              + " 3 đơn tới hạn trong kỳ. averageTurnaroundHours: từ lúc lab nhận đơn tới lúc trả"
              + " phim, null khi kỳ không có đơn trả. cancelledInPeriod.bySystem gồm cả đơn khách"
              + " từ chối ngày hẹn mới (UC72). labsOverdueScanDeletion (UC75, BR-65): số lab hiện có"
              + " đơn chưa xác nhận xoá bản sao scan sau hạn 7 ngày.",
      responses =
          @ApiResponse(
              responseCode = "200",
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = AdminDashboardOverviewResponse.class),
                      examples = @ExampleObject(OVERVIEW_EXAMPLE))))
  public AdminDashboardOverviewResponse getOverview(
      @Valid @ParameterObject @ModelAttribute DashboardPeriodRequest request) {
    return adminDashboardService.getOverview(request);
  }
}
