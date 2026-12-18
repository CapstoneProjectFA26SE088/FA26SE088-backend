package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionDebtFilter;
import com.fa26se088.filmlink.dto.payment.request.CreateManualDebtReminderRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtDetailResponse;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtSummaryResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtReminderResponse;
import com.fa26se088.filmlink.dto.payment.response.LabSanctionResponse;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.CommissionDebtService;
import com.fa26se088.filmlink.service.payment.LabSanctionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin quản trị hàng đợi công nợ hoa hồng, nhắc nợ thủ công và chế tài Lab (UC32, UC33, UC34). */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Commission Debts & Sanctions (Admin)",
    description = "Hàng đợi công nợ hoa hồng toàn sàn, nhắc nợ và chế tài quá hạn (UC33, UC34)")
public class AdminCommissionDebtController {

  private final CommissionDebtService debtService;
  private final LabSanctionService labSanctionService;

  @GetMapping("/commission-debts")
  @Operation(
      summary =
          "[Admin] Hàng đợi công nợ hoa hồng toàn sàn, lọc theo trạng thái, quá hạn, có biên lai chờ duyệt, kỳ nợ và lab")
  public PageResponse<AdminCommissionDebtSummaryResponse> searchDebts(
      @RequestParam(required = false) CommissionDebtStatus status,
      @RequestParam(required = false) Boolean overdueOnly,
      @RequestParam(required = false) Boolean hasPendingReport,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate billingPeriod,
      @RequestParam(required = false) Long filmLabId,
      @PageableDefault(size = 20, sort = "dueDate", direction = Sort.Direction.ASC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    AdminCommissionDebtFilter filter =
        new AdminCommissionDebtFilter(
            status, overdueOnly, hasPendingReport, billingPeriod, filmLabId);
    return debtService.searchAdminDebts(filter, pageable, admin);
  }

  @GetMapping("/commission-debts/{id}")
  @Operation(
      summary =
          "[Admin] Hồ sơ chi tiết một kỳ nợ hoa hồng kèm bảng kê hoa hồng đơn, biên lai nộp nợ có chữ ký, lịch sử nhắc nợ và chế tài")
  public AdminCommissionDebtDetailResponse getDebtDetail(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount admin) {
    return debtService.getAdminDebtDetail(id, admin);
  }

  @PostMapping("/commission-debts/{id}/reminders")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "[Admin] Ghi nhận kết quả liên hệ nhắc nợ thủ công (BR-22)")
  public CommissionDebtReminderResponse recordManualReminder(
      @PathVariable("id") Long id,
      @Valid @RequestBody CreateManualDebtReminderRequest request,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return labSanctionService.recordManualReminder(id, request, admin);
  }

  @GetMapping("/lab-sanctions")
  @Operation(
      summary = "[Admin] Danh sách chế tài nợ hoa hồng quá hạn của các Film Lab (UC34, BR-21)")
  public PageResponse<LabSanctionResponse> listSanctions(
      @RequestParam(required = false, defaultValue = "true") Boolean activeOnly,
      @RequestParam(required = false) Short sanctionLevel,
      @RequestParam(required = false) Long filmLabId,
      @PageableDefault(size = 20, sort = "appliedAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return labSanctionService.listSanctions(activeOnly, sanctionLevel, filmLabId, pageable, admin);
  }
}
