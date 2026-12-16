package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.UpdateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.LabReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC37: Photographer đánh giá lab sau khi đơn hoàn tất (BR-33). Gồm cả PHOTOGRAPHY_EXPERT
 * (BR-05).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHER')")
@Tag(name = "Lab Reviews", description = "Photographer đánh giá lab (UC37)")
public class LabReviewController {

  private final LabReviewService labReviewService;

  @PostMapping(path = "/orders/{orderId}/review", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Đánh giá lab cho đơn đã CLOSED, mỗi đơn một lần",
      description =
          "UC37, BR-33. Part `data` (JSON, Content-Type application/json): rating 1–5, content"
              + " 20–2000 ký tự. Part `photos`: 0–5 ảnh JPG/PNG ≤ 10 MB. Đơn chưa CLOSED hoặc đã"
              + " huỷ → 422 REVIEW_ORDER_NOT_ELIGIBLE; đã có đánh giá → 409 REVIEW_ALREADY_EXISTS;"
              + " ảnh sai định dạng / quá dung lượng → 400 VALIDATION_ERROR (messageCode MSG08);"
              + " đơn của người khác → 404 ORDER_NOT_FOUND.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabReviewResponse create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long orderId,
      @Valid @RequestPart("data") CreateLabReviewRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
    return labReviewService.create(account.id(), orderId, data, photos);
  }

  @GetMapping("/orders/{orderId}/review")
  @Operation(
      summary = "Đánh giá của đơn này",
      description =
          "UC37. Chưa có → 404 REVIEW_NOT_FOUND kèm canReview; canReview = false thì reasonIfNot ="
              + " ORDER_NOT_CLOSED hoặc ORDER_CANCELLED. Đơn của người khác → 404 ORDER_NOT_FOUND"
              + " (không có canReview).")
  public LabReviewResponse getByOrder(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long orderId) {
    return labReviewService.getByOrder(account.id(), orderId);
  }

  @PutMapping(path = "/reviews/{reviewId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Sửa đánh giá trong 7 ngày kể từ lúc tạo",
      description =
          "UC37. Part `data`: rating, content, keepPhotoIds (id ảnh cũ giữ lại; [] = bỏ hết; không"
              + " gửi = giữ nguyên). Part `photos`: ảnh mới, xếp sau ảnh giữ lại; tổng ≤ 5. Quá hạn"
              + " → 422 REVIEW_EDIT_WINDOW_EXPIRED; đánh giá đang bị ẩn / gỡ → 409"
              + " REVIEW_NOT_VISIBLE; của người khác → 404 REVIEW_NOT_FOUND.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabReviewResponse update(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long reviewId,
      @Valid @RequestPart("data") UpdateLabReviewRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
    return labReviewService.update(account.id(), reviewId, data, photos);
  }

  @GetMapping("/me/reviews")
  @Operation(summary = "Các đánh giá tôi đã viết, mới nhất trước (UC37)")
  public PageResponse<LabReviewResponse> getMyReviews(
      @AuthenticationPrincipal AuthenticatedAccount account, @ParameterObject Pageable pageable) {
    return labReviewService.getMyReviews(account.id(), pageable);
  }
}
