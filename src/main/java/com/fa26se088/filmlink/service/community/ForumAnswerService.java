package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.SaveForumAnswerRequest;
import com.fa26se088.filmlink.dto.community.response.ForumAnswerResponse;
import org.springframework.data.domain.Pageable;

/**
 * Câu trả lời của Forum (UC41). Câu trả lời không tồn tại, không hiển thị hoặc không thuộc người gọi
 * → 404 {@code FORUM_ANSWER_NOT_FOUND}.
 */
public interface ForumAnswerService {

  /** Câu trả lời đang hiển thị: câu hay nhất đứng đầu, còn lại cũ nhất trước. */
  PageResponse<ForumAnswerResponse> getAnswers(Long viewerId, Long threadId, Pageable pageable);

  /** Trả lời thread đang hiển thị; đã khoá → 409 {@code FORUM_THREAD_LOCKED}. */
  ForumAnswerResponse create(Long accountId, Long threadId, SaveForumAnswerRequest request);

  /**
   * Người viết sửa câu trả lời. Câu trả lời đang bị ẩn → 409 {@code FORUM_CONTENT_NOT_VISIBLE};
   * thread đã khoá → 409 {@code FORUM_THREAD_LOCKED}; thread không hiển thị → 404.
   */
  ForumAnswerResponse update(Long accountId, Long answerId, SaveForumAnswerRequest request);

  /** Người viết gỡ ({@code REMOVED}); đang là câu hay nhất thì bỏ chọn. Gỡ lại không lỗi. */
  void remove(Long accountId, Long answerId);
}
