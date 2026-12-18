package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionFilter;
import com.fa26se088.filmlink.dto.payment.request.CreateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionRateRuleResponse;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.AdminCommissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin quản trị sổ cái hoa hồng toàn sàn và quy tắc tỷ lệ hoa hồng riêng (UC54, BR-10). */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Commissions & Rate Rules (Admin)",
    description = "Sổ cái hoa hồng toàn sàn và cấu hình tỷ lệ hoa hồng riêng (UC54, BR-10)")
public class AdminCommissionController {

  private final AdminCommissionService adminCommissionService;

  @GetMapping("/commissions")
  @Operation(
      summary =
          "[Admin] Sổ cái hoa hồng toàn hệ thống, lọc theo loại (ORDER/SALE), phương thức thu (DEDUCTED/DEBT), trạng thái, lab và thời gian")
  public PageResponse<AdminCommissionResponse> searchCommissions(
      @RequestParam(required = false) CommissionKind kind,
      @RequestParam(required = false) CommissionCollectionMode collectionMode,
      @RequestParam(required = false) CommissionStatus status,
      @RequestParam(required = false) Long filmLabId,
      @RequestParam(required = false) Long commissionDebtId,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    AdminCommissionFilter filter =
        new AdminCommissionFilter(
            kind, collectionMode, status, filmLabId, commissionDebtId, from, to);
    return adminCommissionService.searchCommissions(filter, pageable, admin);
  }

  @GetMapping("/commission-rate-rules")
  @Operation(summary = "[Admin] Danh sách quy tắc tỷ lệ hoa hồng riêng theo Film Lab / Service Package")
  public PageResponse<CommissionRateRuleResponse> listRateRules(
      @RequestParam(required = false) CommissionRateRuleTargetType targetType,
      @RequestParam(required = false) Long filmLabId,
      @RequestParam(required = false) Long servicePackageId,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return adminCommissionService.listRateRules(
        targetType, filmLabId, servicePackageId, pageable, admin);
  }

  @PostMapping("/commission-rate-rules")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "[Admin] Tạo quy tắc tỷ lệ hoa hồng riêng (0–30%, UC54, BR-10)")
  public CommissionRateRuleResponse createRateRule(
      @Valid @RequestBody CreateCommissionRateRuleRequest request,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return adminCommissionService.createRateRule(request, admin);
  }

  @PutMapping("/commission-rate-rules/{id}")
  @Operation(summary = "[Admin] Cập nhật tỷ lệ hoa hồng riêng (0–30%) và ghi chú (UC54, BR-10)")
  public CommissionRateRuleResponse updateRateRule(
      @PathVariable("id") Long id,
      @Valid @RequestBody UpdateCommissionRateRuleRequest request,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return adminCommissionService.updateRateRule(id, request, admin);
  }

  @DeleteMapping("/commission-rate-rules/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "[Admin] Xoá quy tắc tỷ lệ hoa hồng riêng (UC54, BR-10)")
  public void deleteRateRule(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount admin) {
    adminCommissionService.deleteRateRule(id, admin);
  }
}
