package com.fa26se088.filmlink.mapper.community;

import com.fa26se088.filmlink.dto.community.response.CommunityPhotoResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.LabReviewResponse;
import com.fa26se088.filmlink.entity.community.LabReview;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Component;

/** Chuyển {@link LabReview} sang DTO. Link ảnh do service tạo rồi truyền vào. */
@Component
public class LabReviewMapper {

  /** {@code publicView}: bỏ id đơn và mã đơn khỏi response công khai (NFR-PRI-04). */
  public LabReviewResponse toResponse(
      LabReview review,
      boolean publicView,
      String orderCode,
      String labName,
      LabReviewAuthorResponse author,
      List<CommunityPhotoResponse> photos,
      Instant editableUntil) {
    return new LabReviewResponse(
        review.getId(),
        publicView ? null : review.getServiceOrderId(),
        publicView ? null : orderCode,
        review.getFilmLabId(),
        labName,
        review.getRating(),
        review.getContent(),
        photos,
        review.getStatus(),
        author,
        review.getLabReply(),
        review.getLabRepliedAt(),
        review.getCreatedAt(),
        review.getUpdatedAt(),
        editableUntil);
  }
}
