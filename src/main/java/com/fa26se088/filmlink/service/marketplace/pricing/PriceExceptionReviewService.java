package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ReviewPriceExceptionRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.PriceExceptionReviewResponse;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import org.springframework.data.domain.Pageable;

/**
 * Service quản trị hàng đợi rà soát ngoại lệ giá ({@code PR-02} cực đoan và {@code PR-08} cụm tin
 * spam) dành cho Admin (Layer 4B, V4 Algo 6).
 */
public interface PriceExceptionReviewService {

  /** Liệt kê phân trang các bản ghi rà soát ngoại lệ giá, lọc tùy chọn theo trạng thái và mã luật. */
  PageResponse<PriceExceptionReviewResponse> listReviews(
      PriceExceptionReviewStatus status, String triggerRuleCode, Pageable pageable);

  /** Xem chi tiết một bản ghi rà soát ngoại lệ giá kèm ngữ cảnh snapshot tham khảo. */
  PriceExceptionReviewResponse getReview(Long reviewId);

  /**
   * Admin rà soát và kết luận một bản ghi ngoại lệ giá ({@code ACKNOWLEDGED} hoặc {@code FLAGGED}),
   * ghi nhận thời điểm, tài khoản xử lý và audit log trước/sau.
   */
  PriceExceptionReviewResponse reviewException(
      Long reviewId, ReviewPriceExceptionRequest request, Long adminAccountId);
}
