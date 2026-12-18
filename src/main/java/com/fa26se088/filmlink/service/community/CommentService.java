package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import org.springframework.data.domain.Pageable;

/** Bình luận bài Photo Feed (UC39). */
public interface CommentService {

  /** Bình luận {@code VISIBLE} của bài đang hiển thị, cũ nhất trước. */
  PageResponse<FeedCommentResponse> getComments(Long viewerId, Long postId, Pageable pageable);

  /** Bình luận một bài; bài đã ẩn / gỡ → 409 {@code FEED_POST_NOT_VISIBLE}. */
  FeedCommentResponse create(Long accountId, Long postId, CreateFeedCommentRequest request);

  /** Người viết gỡ bình luận ({@code REMOVED}, không xoá vật lý); gỡ lại không lỗi. */
  void remove(Long accountId, Long commentId);
}
