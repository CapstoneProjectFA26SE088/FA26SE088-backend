package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.ReplyLabReviewRequest;
import com.fa26se088.filmlink.dto.community.request.UpdateLabReviewRequest;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewSummaryResponse;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/**
 * Đánh giá lab (UC37) và lab trả lời (UC38). Đơn hoặc đánh giá không thuộc người gọi → 404,
 * không lộ
 * là có tồn tại.
 */
public interface LabReviewService {

  /** UC37, BR-33: chủ đơn đánh giá đơn {@code CLOSED}, mỗi đơn một lần, kèm 0–5 ảnh. */
  LabReviewResponse create(
      Long accountId, Long orderId, CreateLabReviewRequest request, List<MultipartFile> photos);

  /**
   * UC37: đánh giá của đơn. Chưa có → 404 {@code REVIEW_NOT_FOUND} kèm {@code canReview}, {@code
   * reasonIfNot}.
   */
  LabReviewResponse getByOrder(Long accountId, Long orderId);

  /** UC37: người viết sửa trong {@code LAB_REVIEW_EDIT_DAYS} ngày; tổng ảnh sau khi sửa ≤ 5. */
  LabReviewResponse update(
      Long accountId, Long reviewId, UpdateLabReviewRequest request, List<MultipartFile> photos);

  /** Các đánh giá mình đã viết (mọi trạng thái), mới nhất trước. */
  PageResponse<LabReviewResponse> getMyReviews(Long accountId, Pageable pageable);

  /** Đánh giá {@code VISIBLE} của lab cho mọi người; {@code rating} tuỳ chọn 1–5. */
  PageResponse<LabReviewResponse> getPublicReviews(
      Long filmLabId, Integer rating, Pageable pageable);

  /** Điểm trung bình và phân bố số sao, chỉ tính đánh giá {@code VISIBLE}. */
  LabReviewSummaryResponse getPublicSummary(Long filmLabId);

  /** UC38: đánh giá của lab mình, mọi trạng thái; {@code replied} tuỳ chọn. */
  PageResponse<LabReviewResponse> getLabReviews(
      Long ownerAccountId, Boolean replied, Pageable pageable);

  /** UC38: lab tạo hoặc sửa câu trả lời duy nhất cho một đánh giá đang hiển thị. */
  LabReviewResponse reply(Long ownerAccountId, Long reviewId, ReplyLabReviewRequest request);
}
