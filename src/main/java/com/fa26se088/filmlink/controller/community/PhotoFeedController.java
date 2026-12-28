package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.request.SaveFeedPostRequest;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.dto.community.response.FeedLikeResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.CommentService;
import com.fa26se088.filmlink.service.community.PhotoFeedService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC39: đăng, sửa, gỡ bài Photo Feed; thích và bình luận. Đăng / sửa / gỡ bài chỉ dành cho
 * Photographer, Photography Expert và Film Lab Owner; Admin, Moderator nhận 403. Thích và bình luận
 * mở cho mọi tài khoản đã đăng nhập.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Photo Feed", description = "Bài Photo Feed và bài PR của lab (UC39)")
public class PhotoFeedController {

  private static final String CAN_POST = "hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')";

  private final PhotoFeedService photoFeedService;
  private final CommentService commentService;

  @PostMapping(path = "/feed/posts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize(CAN_POST)
  @Operation(
      summary = "Đăng bài kèm 1–10 ảnh",
      description =
          "UC39. Part `data` (JSON, Content-Type application/json): caption ≤ 2000, filmStockId"
              + " hoặc filmStockNameText ≤ 100 (gửi cả hai → 400 FEED_FILM_STOCK_CONFLICT), camera"
              + " ≤ 100, filmLabId (Film Lab Owner: bỏ qua, luôn là lab của mình). Part `images`:"
              + " 1–10 ảnh JPG/PNG ≤ 10 MB; sai số lượng → 400 FEED_IMAGE_COUNT_INVALID; ảnh sai"
              + " định dạng / quá dung lượng → 400 VALIDATION_ERROR (messageCode MSG08).")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public FeedPostResponse create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestPart("data") SaveFeedPostRequest data,
      @RequestPart(value = "images", required = false) List<MultipartFile> images) {
    return photoFeedService.create(account, data, images);
  }

  @PutMapping("/feed/posts/{postId}")
  @PreAuthorize(CAN_POST)
  @Operation(
      summary = "Sửa caption và các tag của bài mình; ảnh giữ nguyên",
      description =
          "UC39. Thay toàn bộ các trường: trường không gửi hoặc null là xoá giá trị. Bài đang bị ẩn"
              + " / đã gỡ → 409 FEED_POST_NOT_VISIBLE; bài của người khác → 404.")
  public FeedPostResponse update(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long postId,
      @Valid @RequestBody SaveFeedPostRequest request) {
    return photoFeedService.update(account, postId, request);
  }

  @DeleteMapping("/feed/posts/{postId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize(CAN_POST)
  @Operation(summary = "Gỡ bài của mình (chuyển REMOVED, không xoá vật lý); gỡ lại vẫn 204 (UC39)")
  public void remove(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long postId) {
    photoFeedService.remove(account.id(), postId);
  }

  @GetMapping("/me/feed/posts")
  @Operation(summary = "Bài của tôi, mọi trạng thái, mới nhất trước (UC39)")
  public PageResponse<FeedPostResponse> getMyPosts(
      @AuthenticationPrincipal AuthenticatedAccount account, @ParameterObject Pageable pageable) {
    return photoFeedService.getMyPosts(account.id(), pageable);
  }

  @PutMapping("/feed/posts/{postId}/like")
  @Operation(summary = "Thích bài; gọi lại vẫn một lượt. Bài đã ẩn / gỡ → 409 (UC39)")
  public FeedLikeResponse like(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long postId) {
    return photoFeedService.like(account.id(), postId);
  }

  @DeleteMapping("/feed/posts/{postId}/like")
  @Operation(summary = "Bỏ thích bài; chưa thích vẫn 200. Bài đã ẩn / gỡ → 409 (UC39)")
  public FeedLikeResponse unlike(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long postId) {
    return photoFeedService.unlike(account.id(), postId);
  }

  @PostMapping("/feed/posts/{postId}/comments")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Bình luận bài, 1–1000 ký tự. Bài đã ẩn / gỡ → 409 (UC39)")
  public FeedCommentResponse comment(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long postId,
      @Valid @RequestBody CreateFeedCommentRequest request) {
    return commentService.create(account.id(), postId, request);
  }

  @PutMapping("/feed/comments/{commentId}")
  @Operation(
      summary = "Sửa bình luận của mình, 1–1000 ký tự; của người khác → 404",
      description =
          "UC39. Chủ bài không sửa được bình luận của người khác. Bình luận đang bị ẩn / đã gỡ →"
              + " 409 FEED_COMMENT_NOT_VISIBLE; bài đang bị ẩn / đã gỡ → 409 FEED_POST_NOT_VISIBLE.")
  public FeedCommentResponse updateComment(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long commentId,
      @Valid @RequestBody CreateFeedCommentRequest request) {
    return commentService.update(account.id(), commentId, request);
  }

  @DeleteMapping("/feed/comments/{commentId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Người viết hoặc chủ bài gỡ bình luận; người khác → 404, gỡ lại vẫn 204 (UC39)")
  public void removeComment(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long commentId) {
    commentService.remove(account.id(), commentId);
  }
}
