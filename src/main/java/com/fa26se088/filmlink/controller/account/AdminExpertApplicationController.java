package com.fa26se088.filmlink.controller.account;

import com.fa26se088.filmlink.dto.account.request.RejectExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicationResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.account.ExpertApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC10: Admin xét hồ sơ nâng cấp Photography Expert. */
@RestController
@RequestMapping("/api/v1/admin/expert-applications")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Expert Applications (Admin)", description = "Xét hồ sơ Photography Expert (UC10)")
public class AdminExpertApplicationController {

  private final ExpertApplicationService expertApplicationService;

  @GetMapping
  @Operation(summary = "Hàng đợi hồ sơ Expert theo trạng thái, cũ nhất trước (UC10)")
  public PageResponse<ExpertApplicationResponse> getApplications(
      @RequestParam(defaultValue = "PENDING_REVIEW") ExpertApplicationStatus status,
      @ParameterObject Pageable pageable) {
    return expertApplicationService.getApplications(status, pageable);
  }

  @GetMapping("/{id}")
  @Operation(summary = "Chi tiết hồ sơ kèm người nộp và số đơn đã CLOSED (UC10)")
  public ExpertApplicationResponse getApplication(@PathVariable Long id) {
    return expertApplicationService.getApplication(id);
  }

  @PostMapping("/{id}/approve")
  @Operation(
      summary = "Duyệt hồ sơ, người nộp thành PHOTOGRAPHY_EXPERT",
      description = "UC10, BR-02. Hồ sơ đã xử lý → 409 EXPERT_APPLICATION_ALREADY_DECIDED.")
  public ExpertApplicationResponse approve(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return expertApplicationService.approve(account.id(), id);
  }

  @PostMapping("/{id}/reject")
  @Operation(
      summary = "Từ chối hồ sơ kèm lý do 10–500 ký tự",
      description = "UC10. Hồ sơ đã xử lý → 409 EXPERT_APPLICATION_ALREADY_DECIDED.")
  public ExpertApplicationResponse reject(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RejectExpertApplicationRequest request) {
    return expertApplicationService.reject(account.id(), id, request);
  }
}
