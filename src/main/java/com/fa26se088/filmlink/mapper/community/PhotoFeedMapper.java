package com.fa26se088.filmlink.mapper.community;

import com.fa26se088.filmlink.dto.community.response.CommunityPhotoResponse;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.dto.community.response.FeedFilmStockResponse;
import com.fa26se088.filmlink.dto.community.response.FeedLabResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Chuyển bài Photo Feed và bình luận sang DTO. Link ảnh do service tạo rồi truyền vào. */
@Component
public class PhotoFeedMapper {

  /** {@code viewerId} null khi người gọi không đăng nhập. */
  public FeedPostResponse toPostResponse(
      PhotoFeedPost post,
      boolean labPost,
      FeedAuthorResponse author,
      FeedLabResponse lab,
      FeedFilmStockResponse filmStock,
      List<CommunityPhotoResponse> images,
      long likeCount,
      long commentCount,
      boolean likedByMe,
      Long viewerId) {
    return new FeedPostResponse(
        post.getId(),
        labPost,
        author,
        lab,
        post.getCaption(),
        filmStock,
        post.getFilmStockNameText(),
        post.getCamera(),
        images,
        likeCount,
        commentCount,
        likedByMe,
        post.getStatus(),
        post.getCreatedAt(),
        post.getUpdatedAt(),
        Objects.equals(post.getAuthorAccountId(), viewerId));
  }

  /** {@code viewerId} null khi người gọi không đăng nhập. */
  public FeedCommentResponse toCommentResponse(
      Comment comment, FeedAuthorResponse author, Long postAuthorId, Long viewerId) {
    boolean byViewer = Objects.equals(comment.getAuthorAccountId(), viewerId);
    return new FeedCommentResponse(
        comment.getId(),
        author,
        comment.getContent(),
        comment.getCreatedAt(),
        comment.getUpdatedAt(),
        byViewer,
        byViewer || Objects.equals(postAuthorId, viewerId));
  }
}
