package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.FeedPostType;
import com.fa26se088.filmlink.dto.community.request.SaveFeedPostRequest;
import com.fa26se088.filmlink.dto.community.response.FeedLikeResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/**
 * Photo Feed và bài PR của lab (UC39). {@code viewerId} là người gọi, null khi không đăng nhập. Bài
 * không tồn tại hoặc không thuộc người gọi → 404 {@code RESOURCE_NOT_FOUND}.
 *
 * <p>UC11, BR-36: bài của tài khoản không còn {@code ACTIVE} coi như đang ẩn, dù {@code status} của
 * bài không đổi. Mở khoá tài khoản thì bài tự hiện lại.
 */
public interface PhotoFeedService {

  /** UC39: đăng bài kèm 1–10 ảnh; bài của Film Lab Owner luôn gắn lab của mình. */
  FeedPostResponse create(
      AuthenticatedAccount account, SaveFeedPostRequest request, List<MultipartFile> images);

  /** UC39: tác giả sửa caption và các tag; ảnh giữ nguyên. */
  FeedPostResponse update(AuthenticatedAccount account, Long postId, SaveFeedPostRequest request);

  /** UC39: tác giả gỡ bài ({@code REMOVED}, không xoá vật lý); gỡ lại không lỗi. */
  void remove(Long accountId, Long postId);

  /** Feed công khai, mới nhất trước; tham số lọc null = không lọc. */
  PageResponse<FeedPostResponse> getFeed(
      Long viewerId, FeedPostType type, Long filmStockId, Long filmLabId, Pageable pageable);

  /** Bài PR của một lab; lab không tồn tại → 404 {@code LAB_NOT_FOUND}. */
  PageResponse<FeedPostResponse> getLabPosts(Long viewerId, Long filmLabId, Pageable pageable);

  /** Chi tiết bài đang hiển thị. */
  FeedPostResponse getPost(Long viewerId, Long postId);

  /** Bài của mình, mọi trạng thái, mới nhất trước. */
  PageResponse<FeedPostResponse> getMyPosts(Long accountId, Pageable pageable);

  /** Bài đang hiển thị của một tác giả, mới nhất trước (LI-01). */
  PageResponse<FeedPostResponse> getPostsByAuthor(Long viewerId, Long authorId, Pageable pageable);

  /** Thích bài; gọi lại không đổi kết quả. */
  FeedLikeResponse like(Long accountId, Long postId);

  /** Bỏ thích bài; chưa thích thì không đổi gì. */
  FeedLikeResponse unlike(Long accountId, Long postId);
}
