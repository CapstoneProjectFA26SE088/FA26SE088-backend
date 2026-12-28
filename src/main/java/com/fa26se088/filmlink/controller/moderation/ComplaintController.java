package com.fa26se088.filmlink.controller.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintStatementRequest;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSubmissionResult;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSummaryResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.moderation.ComplaintService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** UC51: Photographer và Film Lab Owner mở, theo dõi và bổ sung giải trình/bằng chứng khiếu nại. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Complaints", description = "Khiếu nại tiền và đơn hàng (UC51)")
public class ComplaintController {

  private final ComplaintService complaintService;

  @PostMapping(path = "/complaints", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
  @Operation(
      summary = "Mở khiếu nại đơn dịch vụ hoặc gộp vào khiếu nại cùng loại đang mở (UC51, BR-45)",
      description =
          "UC51: multipart part `data` (JSON) và `evidence` (0-10 tệp PDF/JPEG/PNG <= 10MB)."
              + " Trả 201 nếu tạo mới, 200 nếu gộp vào khiếu nại cùng loại đang mở của đơn."
              + " Mã lỗi: ORDER_NOT_FOUND (404), COMPLAINT_WINDOW_EXPIRED (422),"
              + " COMPLAINT_EVIDENCE_INVALID (400), VALIDATION_ERROR (400).")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public ResponseEntity<ComplaintDetailResponse> submitComplaint(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestPart("data") SubmitComplaintRequest data,
      @RequestPart(value = "evidence", required = false) List<MultipartFile> evidence) {
    ComplaintSubmissionResult result =
        complaintService.submitOrderComplaint(account.id(), data, evidence);
    return ResponseEntity.status(result.merged() ? HttpStatus.OK : HttpStatus.CREATED)
        .body(result.complaint());
  }

  @GetMapping("/me/complaints")
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
  @Operation(
      summary = "Danh sách khiếu nại của tôi (UC51)",
      description = "UC51: phân trang các khiếu nại liên quan đến tài khoản hiện tại (mới nhất trước).")
  public PageResponse<ComplaintSummaryResponse> listMyComplaints(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PageableDefault(size = 20) Pageable pageable) {
    return complaintService.listMyComplaints(account.id(), pageable);
  }

  @GetMapping("/complaints/{id}")
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER', 'ADMIN')")
  @Operation(
      summary = "Chi tiết khiếu nại kèm bằng chứng tự động của hệ thống (UC51, UC52)",
      description =
          "UC51, UC52: chỉ 2 bên liên quan hoặc Admin được xem. Mã lỗi: COMPLAINT_NOT_FOUND (404).")
  public ComplaintDetailResponse getComplaintDetail(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return complaintService.getComplaintDetail(id, account);
  }

  @PostMapping(
      path = "/complaints/{id}/statements",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
  @Operation(
      summary = "Bổ sung giải trình cho khiếu nại (UC51, UC52)",
      description =
          "UC51, UC52: multipart part `data` (JSON {content}) và `evidence` tuỳ chọn."
              + " Nếu bên được yêu cầu thông tin phản hồi, trạng thái tự động chuyển về OPEN."
              + " Mã lỗi: COMPLAINT_NOT_FOUND (404), COMPLAINT_STATUS_INVALID (409),"
              + " COMPLAINT_EVIDENCE_INVALID (400).")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public ComplaintDetailResponse addStatement(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestPart("data") SubmitComplaintStatementRequest data,
      @RequestPart(value = "evidence", required = false) List<MultipartFile> evidence) {
    return complaintService.addStatement(id, account.id(), data, evidence);
  }

  @PostMapping(path = "/complaints/{id}/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
  @Operation(
      summary = "Bổ sung tệp bằng chứng cho khiếu nại (UC51, UC52)",
      description =
          "UC51, UC52: multipart part `evidence` (1-10 tệp PDF/JPEG/PNG <= 10MB)."
              + " Mã lỗi: COMPLAINT_NOT_FOUND (404), COMPLAINT_STATUS_INVALID (409),"
              + " COMPLAINT_EVIDENCE_INVALID (400).")
  public ComplaintDetailResponse addEvidence(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @RequestPart(value = "evidence", required = false) List<MultipartFile> evidence) {
    return complaintService.addEvidence(id, account.id(), evidence);
  }
}
