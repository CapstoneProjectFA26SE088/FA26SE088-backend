package com.fa26se088.filmlink.controller.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.RequestComplaintInformationRequest;
import com.fa26se088.filmlink.dto.moderation.request.ResolveComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSummaryResponse;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import com.fa26se088.filmlink.security.CurrentAccount;
import com.fa26se088.filmlink.service.moderation.ComplaintService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC52: quản trị và giải quyết khiếu nại dành cho Admin. */
@RestController
@RequestMapping("/api/v1/admin/complaints")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Complaints - Admin", description = "Giải quyết khiếu nại tiền và đơn hàng (Admin, UC52)")
public class AdminComplaintController {

  private final ComplaintService complaintService;

  @GetMapping
  @Operation(
      summary = "[Admin] Hàng đợi khiếu nại (UC52)",
      description =
          "UC52: lọc theo status, complaintType, labId; sắp xếp cũ nhất trước (FIFO).")
  public PageResponse<ComplaintSummaryResponse> listAdminComplaints(
      @RequestParam(required = false) ComplaintStatus status,
      @RequestParam(required = false) ComplaintType complaintType,
      @RequestParam(required = false) Long labId,
      @PageableDefault(size = 20) Pageable pageable) {
    return complaintService.listAdminComplaints(status, complaintType, labId, pageable);
  }

  @PostMapping("/{id}/information-requests")
  @Operation(
      summary = "[Admin] Yêu cầu bổ sung thông tin cho khiếu nại (UC52)",
      description =
          "UC52: chuyển OPEN → AWAITING_INFORMATION với thời hạn COMPLAINT_INFO_RESPONSE_DAYS"
              + " (7 ngày) và gửi thông báo cho bên được yêu cầu. Mã lỗi: COMPLAINT_NOT_FOUND (404),"
              + " COMPLAINT_STATUS_INVALID (409), VALIDATION_ERROR (400).")
  public ComplaintDetailResponse requestInformation(
      @PathVariable Long id, @Valid @RequestBody RequestComplaintInformationRequest request) {
    return complaintService.requestInformation(id, request, CurrentAccount.require().id());
  }

  @PostMapping("/{id}/resolution")
  @Operation(
      summary = "[Admin] Phán quyết giải quyết khiếu nại (UC52, UH-24)",
      description =
          "UC52: chuyển khiếu nại sang RESOLVED, tuỳ chọn hoàn tiền qua PaymentService (lỗi cổng"
              + " hoặc PAY_AT_LAB giữ AWAITING_MANUAL) và miễn/điều chỉnh hoa hồng gắn complaint_id."
              + " Mã lỗi: COMPLAINT_NOT_FOUND (404), COMPLAINT_STATUS_INVALID (409),"
              + " COMPLAINT_REFUND_EXCEEDS_PAID (422), VALIDATION_ERROR (400).")
  public ComplaintDetailResponse resolveComplaint(
      @PathVariable Long id, @Valid @RequestBody ResolveComplaintRequest request) {
    return complaintService.resolveComplaint(id, request, CurrentAccount.require().id());
  }
}
