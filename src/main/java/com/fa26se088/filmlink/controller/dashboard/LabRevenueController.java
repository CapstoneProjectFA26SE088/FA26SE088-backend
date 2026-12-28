package com.fa26se088.filmlink.controller.dashboard;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.dashboard.request.RevenueGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueOrderResponse;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.dashboard.LabRevenueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Chủ Film Lab xem báo cáo doanh thu, hoa hồng, giải ngân và công nợ của lab mình (UC15). */
@RestController
@RequestMapping("/api/v1/film-labs/me/revenue")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(
    name = "Lab Revenue & Reports",
    description = "Báo cáo doanh thu, phân rã và danh sách đơn đóng của Film Lab (UC15, SCR-46)")
public class LabRevenueController {

  private final LabRevenueService labRevenueService;

  @GetMapping
  @Operation(
      summary = "Báo cáo doanh thu và công nợ của Film Lab (UC15, BR-10, BR-20)",
      description =
          "Tổng hợp doanh thu dịch vụ, hoa hồng, doanh thu ròng, phí huỷ, giải ngân đã nhận, công"
              + " nợ tồn đọng và chuỗi thời gian (lấp 0 kỳ rỗng, tối đa 12 tháng). Lỗi:"
              + " VALIDATION_ERROR (400) nếu from > to hoặc kỳ vượt 12 tháng.")
  public ResponseEntity<LabRevenueReportResponse> getMyRevenue(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(defaultValue = "DAY") RevenueGranularity granularity,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(labRevenueService.getMyRevenue(from, to, granularity, owner));
  }

  @GetMapping("/orders")
  @Operation(
      summary = "Danh sách đơn dịch vụ đóng đứng sau báo cáo doanh thu của Film Lab (UC15)",
      description =
          "Liệt kê phân trang các đơn dịch vụ đã đóng trong kỳ (lọc tuỳ chọn theo phương thức"
              + " thanh toán và loại dịch vụ; không nhân dòng với đơn nhiều cuộn).")
  public ResponseEntity<PageResponse<LabRevenueOrderResponse>> getMyRevenueOrders(
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) PaymentMethod paymentMethod,
      @RequestParam(required = false) Long serviceTypeId,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(
        PageResponse.from(
            labRevenueService.getMyRevenueOrders(
                from, to, paymentMethod, serviceTypeId, pageable, owner)));
  }
}
