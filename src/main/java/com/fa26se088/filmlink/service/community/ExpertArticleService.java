package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.SaveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import org.springframework.data.domain.Pageable;

/**
 * Bài viết của Photography Expert (UC42) và đề xuất bài vào Knowledge Base (UC43). Bài không tồn
 * tại hoặc không thuộc người gọi → 404 {@code RESOURCE_NOT_FOUND}.
 */
public interface ExpertArticleService {

  /** UC42, BR-12: đăng bài, hiện công khai ngay. */
  ExpertArticleResponse create(AuthenticatedAccount account, SaveExpertArticleRequest request);

  /** UC42: tác giả sửa bài; bài đang trong Knowledge Base phải chờ duyệt lại. */
  ExpertArticleResponse update(
      AuthenticatedAccount account, Long articleId, SaveExpertArticleRequest request);

  /** UC42: tác giả gỡ bài ({@code REMOVED}, không xoá vật lý); gỡ lại không lỗi. */
  void remove(Long accountId, Long articleId);

  /** UC43: đề xuất bài vào Knowledge Base, chờ Moderator duyệt. */
  ExpertArticleResponse submitToKnowledgeBase(AuthenticatedAccount account, Long articleId);

  /** Bài của mình, mọi trạng thái, mới nhất trước. */
  PageResponse<ExpertArticleResponse> getMyArticles(
      AuthenticatedAccount account, Pageable pageable);

  /**
   * Bài đang hiển thị, mới nhất trước. {@code viewer} null khi không đăng nhập; {@code query} tìm
   * trong tiêu đề, không phân biệt hoa thường.
   */
  PageResponse<ExpertArticleResponse> getPublicArticles(
      AuthenticatedAccount viewer, ExpertArticleCategory category, String query, Pageable pageable);

  /** Chi tiết bài đang hiển thị. */
  ExpertArticleResponse getPublicArticle(AuthenticatedAccount viewer, Long articleId);
}
