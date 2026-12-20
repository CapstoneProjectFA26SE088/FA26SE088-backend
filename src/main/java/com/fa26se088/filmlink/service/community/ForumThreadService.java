package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.LockForumThreadRequest;
import com.fa26se088.filmlink.dto.community.request.SaveForumThreadRequest;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadSummaryResponse;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import org.springframework.data.domain.Pageable;

/**
 * Thread của Forum (UC41). {@code viewerId} là người gọi, null khi không đăng nhập. Thread không tồn
 * tại, không hiển thị hoặc không thuộc người gọi → 404 {@code FORUM_THREAD_NOT_FOUND}.
 */
public interface ForumThreadService {

  /**
   * Danh sách công khai, mới nhất trước.
   *
   * @param topic null = mọi chủ đề
   * @param unansweredOnly chỉ thread chưa có câu trả lời đang hiển thị
   * @param query tìm trong tiêu đề, 2–100 ký tự; null hoặc trống = không lọc
   */
  PageResponse<ForumThreadSummaryResponse> getThreads(
      ForumTopic topic, boolean unansweredOnly, String query, Pageable pageable);

  /** Chi tiết thread đang hiển thị. */
  ForumThreadResponse getThread(Long viewerId, Long threadId);

  /** Thread của mình, mọi trạng thái trừ {@code REMOVED}, mới nhất trước. */
  PageResponse<ForumThreadSummaryResponse> getMyThreads(Long accountId, Pageable pageable);

  ForumThreadResponse create(Long accountId, SaveForumThreadRequest request);

  /**
   * Tác giả sửa thread đang hiển thị. Đang bị ẩn → 409 {@code FORUM_CONTENT_NOT_VISIBLE}; đã khoá →
   * 409 {@code FORUM_THREAD_LOCKED}.
   */
  ForumThreadResponse update(Long accountId, Long threadId, SaveForumThreadRequest request);

  /** Tác giả gỡ thread ({@code REMOVED}, không xoá vật lý); gỡ lại không lỗi. */
  void remove(Long accountId, Long threadId);

  /** Tác giả thread chọn câu trả lời hay nhất, thay câu cũ nếu có. */
  ForumThreadResponse acceptAnswer(Long accountId, Long threadId, Long answerId);

  /** Tác giả thread bỏ chọn; chưa chọn câu nào thì không đổi gì. */
  ForumThreadResponse clearAcceptedAnswer(Long accountId, Long threadId);

  /** Moderator khoá; đã khoá → 409 {@code FORUM_THREAD_LOCK_INVALID}. */
  ForumThreadResponse lock(Long moderatorId, Long threadId, LockForumThreadRequest request);

  /** Moderator mở khoá; chưa khoá → 409 {@code FORUM_THREAD_LOCK_INVALID}. */
  ForumThreadResponse unlock(Long moderatorId, Long threadId);
}
