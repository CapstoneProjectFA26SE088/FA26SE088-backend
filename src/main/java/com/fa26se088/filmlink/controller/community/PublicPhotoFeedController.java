package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.FeedPostType;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.CommentService;
import com.fa26se088.filmlink.service.community.PhotoFeedService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC05, UC39: xem Photo Feed không cần đăng nhập. Gửi kèm access token thì {@code likedByMe},
 * {@code
 * editable}, {@code deletable} tính theo người gọi; không có token thì đều {@code false}.
 */
@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
@Tag(name = "Photo Feed (Public)", description = "Xem Photo Feed và bài PR của lab (UC05, UC39)")
public class PublicPhotoFeedController {

  private final PhotoFeedService photoFeedService;
  private final CommentService commentService;

  @GetMapping("/feed/posts")
  @Operation(
      summary = "Feed mới nhất trước; type = LAB chỉ bài PR của lab, USER chỉ bài người dùng")
  public PageResponse<FeedPostResponse> getFeed(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @RequestParam(required = false) FeedPostType type,
      @RequestParam(required = false) Long filmStockId,
      @RequestParam(required = false) Long filmLabId,
      @ParameterObject Pageable pageable) {
    return photoFeedService.getFeed(viewerId(account), type, filmStockId, filmLabId, pageable);
  }

  @GetMapping("/feed/posts/{postId}")
  @Operation(
      summary = "Chi tiết bài đang hiển thị; bài đã ẩn / gỡ hoặc tác giả bị khoá → 404",
      description =
          "UC39, BR-36. Tác giả bị Admin khoá hoặc vô hiệu hoá thì bài không còn ở feed, trang lab"
              + " và ở đây; mở khoá thì hiện lại. Khoá tạm của Moderator không ẩn bài.")
  public FeedPostResponse getPost(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long postId) {
    return photoFeedService.getPost(viewerId(account), postId);
  }

  @GetMapping("/film-labs/{labId}/posts")
  @Operation(summary = "Bài PR của lab, mới nhất trước")
  public PageResponse<FeedPostResponse> getLabPosts(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long labId,
      @ParameterObject Pageable pageable) {
    return photoFeedService.getLabPosts(viewerId(account), labId, pageable);
  }

  @GetMapping("/feed/posts/{postId}/comments")
  @Operation(
      summary = "Bình luận đang hiển thị của bài, cũ nhất trước",
      description =
          "UC39, BR-36. Người viết không còn ACTIVE thì bình luận vẫn còn nhưng author.accountId ="
              + " null: chỉ hiện tên, không gắn link.")
  public PageResponse<FeedCommentResponse> getComments(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long postId,
      @ParameterObject Pageable pageable) {
    return commentService.getComments(viewerId(account), postId, pageable);
  }

  private static Long viewerId(AuthenticatedAccount account) {
    return account == null ? null : account.id();
  }
}
