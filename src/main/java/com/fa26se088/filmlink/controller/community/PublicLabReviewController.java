package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewSummaryResponse;
import com.fa26se088.filmlink.service.community.LabReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC05, UC37: đánh giá công khai của lab, không cần đăng nhập. */
@RestController
@RequestMapping("/api/v1/public/film-labs/{labId}/reviews")
@RequiredArgsConstructor
@Tag(name = "Lab Reviews (Public)", description = "Đánh giá công khai của lab (UC05, UC37)")
public class PublicLabReviewController {

  private final LabReviewService labReviewService;

  @GetMapping
  @Operation(
      summary = "Đánh giá đang hiển thị của lab, mới nhất trước; lọc tuỳ chọn theo số sao",
      description =
          "author chỉ có displayName và avatarUrl; không có serviceOrderId,"
              + " orderCode. rating ngoài 1–5 → 400; lab không tồn tại → 404"
              + " LAB_NOT_FOUND.")
  public PageResponse<LabReviewResponse> getReviews(
      @PathVariable Long labId,
      @RequestParam(required = false) Integer rating,
      @ParameterObject Pageable pageable) {
    return labReviewService.getPublicReviews(labId, rating, pageable);
  }

  @GetMapping("/summary")
  @Operation(
      summary = "Điểm trung bình, số đánh giá và phân bố số sao của lab",
      description = "Chỉ tính đánh giá VISIBLE. Chưa có đánh giá nào thì averageRating = null.")
  public LabReviewSummaryResponse getSummary(@PathVariable Long labId) {
    return labReviewService.getPublicSummary(labId);
  }
}
