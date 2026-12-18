package com.fa26se088.filmlink.controller.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.SubmitContentReportRequest;
import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.moderation.ContentReportService;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC49, BR-04: Photographer, Photography Expert và Film Lab Owner báo cáo nội dung vi phạm. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
@Tag(name = "Content Report", description = "Báo cáo nội dung vi phạm (UC49)")
public class ContentReportController {

  private final ContentReportService contentReportService;

  @PostMapping("/content-reports")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Báo cáo bài feed, bình luận hoặc đánh giá lab",
      description =
          "UC49. description ≤ 500, bắt buộc khi violationType = OTHER. Loại chưa hỗ trợ → 400"
              + " REPORT_TARGET_NOT_SUPPORTED; nội dung của mình → 400 REPORT_OWN_CONTENT; nội dung"
              + " không còn hiển thị → 404; đã báo cáo → 409 REPORT_ALREADY_SUBMITTED; hết hạn mức"
              + " ngày → 429 REPORT_DAILY_LIMIT_EXCEEDED.")
  public MyContentReportResponse submit(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody SubmitContentReportRequest request) {
    return contentReportService.submit(account.id(), request);
  }

  @GetMapping("/me/content-reports")
  @Operation(summary = "Báo cáo của tôi, mới nhất trước; kết quả ở mức chung (UC49)")
  public PageResponse<MyContentReportResponse> getMyReports(
      @AuthenticationPrincipal AuthenticatedAccount account, @ParameterObject Pageable pageable) {
    return contentReportService.getMyReports(account.id(), pageable);
  }
}
