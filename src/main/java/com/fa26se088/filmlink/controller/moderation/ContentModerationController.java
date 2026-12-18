package com.fa26se088.filmlink.controller.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.BulkDismissReportsRequest;
import com.fa26se088.filmlink.dto.moderation.request.ModerationDecisionRequest;
import com.fa26se088.filmlink.dto.moderation.request.RestoreModerationActionRequest;
import com.fa26se088.filmlink.dto.moderation.response.BulkDismissReportsResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationActionResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationQueueItemResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ReporterReportResponse;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.moderation.ModerationDecisionService;
import com.fa26se088.filmlink.service.moderation.ModerationQueueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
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

/** UC50: Moderator (và Admin, BR-05) xử lý báo cáo nội dung. */
@RestController
@RequestMapping("/api/v1/moderation")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MODERATOR')")
@Tag(name = "Content Moderation", description = "Xử lý báo cáo nội dung (UC50)")
public class ContentModerationController {

  private final ModerationQueueService moderationQueueService;
  private final ModerationDecisionService moderationDecisionService;

  @GetMapping("/reports/queue")
  @Operation(
      summary = "Hàng đợi nội dung bị báo cáo, điểm trọng số cao trước (UC50, UH-29)",
      description =
          "Gom theo nội dung, chỉ tính báo cáo OPEN. violationType: có ít nhất một báo cáo loại"
              + " này. minReports: số báo cáo OPEN tối thiểu, từ 1.")
  public PageResponse<ModerationQueueItemResponse> getQueue(
      @RequestParam(required = false) ModeratableContentType targetType,
      @RequestParam(required = false) ViolationType violationType,
      @RequestParam(required = false) Integer minReports,
      @ParameterObject Pageable pageable) {
    return moderationQueueService.getQueue(targetType, violationType, minReports, pageable);
  }

  @GetMapping("/targets/{targetType}/{targetId}")
  @Operation(summary = "Chi tiết nội dung, báo cáo OPEN, lịch sử xử lý và tác giả (UC50)")
  public ModerationTargetDetailResponse getTarget(
      @PathVariable ModeratableContentType targetType, @PathVariable Long targetId) {
    return moderationQueueService.getTarget(targetType, targetId);
  }

  @PostMapping("/targets/{targetType}/{targetId}/decisions")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Giữ, ẩn hoặc gỡ nội dung; có thể kèm hình phạt tác giả (UC50, UH-30)",
      description =
          "contentRevision lấy từ màn chi tiết. Không còn báo cáo OPEN → 409"
              + " MODERATION_NO_OPEN_REPORT; nội dung đã đổi → 409 MODERATION_CONTENT_CHANGED; sai"
              + " trạng thái → 409 MODERATION_DECISION_INVALID; hình phạt không hợp lệ → 400"
              + " MODERATION_SANCTION_NOT_ALLOWED.")
  public ModerationActionResponse decide(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable ModeratableContentType targetType,
      @PathVariable Long targetId,
      @Valid @RequestBody ModerationDecisionRequest request) {
    return moderationDecisionService.decide(account.id(), targetType, targetId, request);
  }

  @PostMapping("/actions/{actionId}/restore")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Hoàn tác quyết định ẩn / gỡ, gỡ khoá tạm kèm theo (UH-31)",
      description =
          "Nội dung về trạng thái trước quyết định đó: HIDDEN nếu còn lệnh ẩn hiệu lực liền trước,"
              + " ngược lại VISIBLE. Không đủ điều kiện → 409 MODERATION_RESTORE_INVALID.")
  public ModerationActionResponse restore(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long actionId,
      @Valid @RequestBody RestoreModerationActionRequest request) {
    return moderationDecisionService.restore(account.id(), actionId, request);
  }

  @GetMapping("/reporters/{accountId}/reports")
  @Operation(summary = "Báo cáo của một người gửi, mới nhất trước (UH-29)")
  public PageResponse<ReporterReportResponse> getReporterReports(
      @PathVariable Long accountId,
      @RequestParam(required = false) ContentReportStatus status,
      @ParameterObject Pageable pageable) {
    return moderationQueueService.getReporterReports(accountId, status, pageable);
  }

  @PostMapping("/reports/bulk-dismiss")
  @Operation(
      summary = "Bác mọi báo cáo OPEN của một người gửi trong tối đa 7 ngày (UH-29)",
      description = "from, to là thời điểm ISO-8601, tính cả hai đầu.")
  public BulkDismissReportsResponse bulkDismiss(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody BulkDismissReportsRequest request) {
    return moderationDecisionService.bulkDismiss(account.id(), request);
  }
}
