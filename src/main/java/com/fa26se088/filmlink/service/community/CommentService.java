package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import org.springframework.data.domain.Pageable;

/**
 * Bình luận bài Photo Feed (UC39). Bài của tài khoản không còn {@code ACTIVE} coi như đang ẩn
 * (UC11, BR-36).
 */
public interface CommentService {

  /**
   * Bình luận {@code VISIBLE} của bài đang hiển thị, cũ nhất trước. Người viết không còn {@code
   * ACTIVE} thì bình luận vẫn còn, {@code author.accountId} null.
   */
  PageResponse<FeedCommentResponse> getComments(Long viewerId, Long postId, Pageable pageable);

  /** Bình luận một bài; bài đã ẩn / gỡ → 409 {@code FEED_POST_NOT_VISIBLE}. */
  FeedCommentResponse create(Long accountId, Long postId, CreateFeedCommentRequest request);

  /**
   * Người viết sửa bình luận. Của người khác → 404; bình luận đã ẩn / gỡ → 409 {@code
   * FEED_COMMENT_NOT_VISIBLE}; bài đã ẩn / gỡ → 409 {@code FEED_POST_NOT_VISIBLE}.
   */
  FeedCommentResponse update(Long accountId, Long commentId, CreateFeedCommentRequest request);

  /**
   * Người viết hoặc chủ bài gỡ bình luận ({@code REMOVED}, không xoá vật lý); gỡ lại không lỗi. Chủ
   * bài gỡ bình luận của người khác thì ghi audit.
   */
  void remove(Long accountId, Long commentId);
}
