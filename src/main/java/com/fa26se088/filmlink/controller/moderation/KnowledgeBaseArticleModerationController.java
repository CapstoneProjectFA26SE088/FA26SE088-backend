package com.fa26se088.filmlink.controller.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.ApproveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.request.RejectExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ExpertArticleReviewService;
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

/** UC44: Moderator (và Admin, BR-05) duyệt bài Expert vào Knowledge Base của chatbot. */
@RestController
@RequestMapping("/api/v1/moderation/knowledge-base/articles")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MODERATOR')")
@Tag(name = "Knowledge Base (Moderation)", description = "Duyệt bài vào Knowledge Base (UC44)")
public class KnowledgeBaseArticleModerationController {

  private final ExpertArticleReviewService expertArticleReviewService;

  @GetMapping
  @Operation(
      summary = "Hàng đợi bài theo kbStatus, đề xuất cũ nhất trước (UC44)",
      description = "Không có content; đọc toàn văn ở GET /public/expert-articles/{id}.")
  public PageResponse<ExpertArticleResponse> getQueue(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @RequestParam(defaultValue = "PENDING_REVIEW") ExpertArticleKbStatus kbStatus,
      @ParameterObject Pageable pageable) {
    return expertArticleReviewService.getQueue(account, kbStatus, pageable);
  }

  @PostMapping("/{id}/approve")
  @Operation(
      summary = "Duyệt bài vào Knowledge Base",
      description =
          "UC44, BR-29. Bài được lập chỉ mục ngay sau khi lưu; lỗi dịch vụ AI không làm hỏng thao"
              + " tác duyệt. version lấy từ bài đã đọc; bài đã bị sửa hoặc không chờ duyệt → 409"
              + " ARTICLE_KB_REVIEW_INVALID.")
  public ExpertArticleResponse approve(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody ApproveExpertArticleRequest request) {
    return expertArticleReviewService.approve(account, id, request);
  }

  @PostMapping("/{id}/reject")
  @Operation(
      summary = "Từ chối bài kèm lý do 10–500 ký tự",
      description =
          "UC44. version lấy từ bài đã đọc; bài đã bị sửa hoặc không chờ duyệt → 409"
              + " ARTICLE_KB_REVIEW_INVALID.")
  public ExpertArticleResponse reject(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RejectExpertArticleRequest request) {
    return expertArticleReviewService.reject(account, id, request);
  }

  @PostMapping("/{id}/withdraw")
  @Operation(
      summary = "Rút bài khỏi Knowledge Base; bài vẫn hiển thị công khai",
      description = "UC44. Bài không ở trong Knowledge Base → 409 ARTICLE_KB_REVIEW_INVALID.")
  public ExpertArticleResponse withdraw(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return expertArticleReviewService.withdraw(account, id);
  }
}
