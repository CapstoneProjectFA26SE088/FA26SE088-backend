package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.response.ScanQualityQueuedResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityReportResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.ai.ScanQualityAssessmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC57, BR-30: Film Lab Owner xem cảnh báo chất lượng scan của đơn thuộc lab mình. Chỉ cảnh báo,
 * không chặn giao scan; Photographer không có endpoint nào.
 */
@RestController
@RequestMapping("/api/v1/lab/orders/{orderId}/scan-quality")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(
    name = "AI - Scan Quality Assessment",
    description =
        "Chấm chất lượng ảnh xem trước (UC57, BR-30): mờ, phơi sáng, độ phân giải. Chấm nền sau khi"
            + " lab upload; kết quả là cảnh báo nội bộ cho lab, không chặn giao scan.")
public class ScanQualityController {

  private final ScanQualityAssessmentService scanQualityAssessmentService;

  @GetMapping
  @Operation(
      summary = "[Film Lab Owner] Kết quả chấm chất lượng scan của một đơn (UC57)",
      description =
          "Chỉ ảnh xem trước hiện hành, theo cuộn rồi số khung. status: ASSESSED | PENDING (chưa"
              + " chấm xong, tải lại sau vài giây; các trường kết quả là null). exposure:"
              + " UNDEREXPOSED | CORRECT | OVEREXPOSED. warning = mờ hoặc sai phơi sáng hoặc thiếu"
              + " độ phân giải, theo thuật toán. lowDetail: ảnh ít chi tiết nên không kết luận mờ."
              + " llmVerdict: NOT_APPLICABLE | CONFIRMED | DISMISSED | UNVERIFIED; DISMISSED gỡ cảnh"
              + " báo mờ / phơi sáng. effectiveWarning là cảnh báo cuối cùng để hiển thị, kèm"
              + " llmReason nếu có. summary.withWarning đếm theo effectiveWarning. Gọi trước khi giao scan: summary.withWarning > 0 thì cảnh báo,"
              + " vẫn cho giao. Ảnh xem trước tối đa 2048 px nên không kết luận về file gốc. Đơn"
              + " không tồn tại hoặc thuộc lab khác → 404 ORDER_NOT_FOUND.")
  public ScanQualityReportResponse getReport(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long orderId) {
    return scanQualityAssessmentService.getOrderReport(account.id(), orderId);
  }

  @PostMapping("/assessments")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      summary = "[Film Lab Owner] Chấm / xác nhận lại các ảnh chưa xong của một đơn (UC57)",
      description =
          "Không có body. Dùng khi ảnh được upload lúc tính năng tắt hoặc chấm bị lỗi; ảnh đã có"
              + " kết quả không chấm lại. Ảnh UNVERIFIED được gửi AI xác nhận lại nếu tính năng xác"
              + " nhận đang bật. Trả 202 {queued}: số ảnh vừa đưa vào hàng chờ (không tính"
              + " ảnh đang được chấm). Đơn không tồn tại hoặc thuộc lab khác → 404 ORDER_NOT_FOUND;"
              + " tính năng đang tắt → 409 SCAN_QUALITY_DISABLED.")
  public ScanQualityQueuedResponse assessMissing(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long orderId) {
    return scanQualityAssessmentService.assessMissing(account.id(), orderId);
  }
}
