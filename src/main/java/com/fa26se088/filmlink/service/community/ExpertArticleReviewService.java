package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.ApproveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.request.RejectExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleKbStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import org.springframework.data.domain.Pageable;

/**
 * Moderator duyệt bài Expert vào Knowledge Base (UC44, BR-12). Domain {@code moderation} gọi xuống.
 * Sai trạng thái, hoặc duyệt / từ chối khi bài đã bị sửa (khác {@code version}) → 409 {@code
 * ARTICLE_KB_REVIEW_INVALID}.
 */
public interface ExpertArticleReviewService {

  /** Bài đang hiển thị theo {@code kbStatus}, đề xuất cũ nhất trước. */
  PageResponse<ExpertArticleResponse> getQueue(
      AuthenticatedAccount moderator, ExpertArticleKbStatus kbStatus, Pageable pageable);

  /** UC44, BR-29: duyệt bài; chatbot trích được sau khi lập chỉ mục. */
  ExpertArticleResponse approve(
      AuthenticatedAccount moderator, Long articleId, ApproveExpertArticleRequest request);

  /** UC44: từ chối bài kèm lý do; tác giả được đề xuất lại. */
  ExpertArticleResponse reject(
      AuthenticatedAccount moderator, Long articleId, RejectExpertArticleRequest request);

  /** UC44: rút bài đã duyệt khỏi Knowledge Base; bài vẫn hiển thị công khai. */
  ExpertArticleResponse withdraw(AuthenticatedAccount moderator, Long articleId);
}
