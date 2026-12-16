package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.ReplyLabReviewRequest;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.LabReviewService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC38: Film Lab Owner xem và trả lời đánh giá của lab mình. */
@RestController
@RequestMapping("/api/v1/lab/reviews")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(name = "Lab Reviews (Lab)", description = "Film Lab Owner trả lời đánh giá (UC38)")
public class LabOwnerReviewController {

  private final LabReviewService labReviewService;

  @GetMapping
  @Operation(
      summary = "Đánh giá của lab mình, mọi trạng thái, mới nhất trước",
      description = "replied = false: chỉ đánh giá chưa trả lời; true: đã trả lời; trống: tất cả.")
  public PageResponse<LabReviewResponse> getReviews(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @RequestParam(required = false) Boolean replied,
      @ParameterObject Pageable pageable) {
    return labReviewService.getLabReviews(account.id(), replied, pageable);
  }

  @PutMapping("/{reviewId}/reply")
  @Operation(
      summary = "Trả lời đánh giá, hoặc sửa câu trả lời đã có",
      description =
          "UC38. reply 1–1000 ký tự. Đánh giá của lab khác → 404 REVIEW_NOT_FOUND; đang bị ẩn / gỡ"
              + " → 409 REVIEW_NOT_VISIBLE.")
  public LabReviewResponse reply(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long reviewId,
      @Valid @RequestBody ReplyLabReviewRequest request) {
    return labReviewService.reply(account.id(), reviewId, request);
  }
}
