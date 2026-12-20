package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.utils.TextUtils;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** UC50: bình luận trên Photo Feed. */
@Service
class ModeratableCommentService extends AbstractModeratableContentService<Comment> {

  private static final int POST_EXCERPT_LENGTH = 200;

  private final CommentRepository commentRepository;
  private final PhotoFeedPostRepository postRepository;

  ModeratableCommentService(
      CommentRepository commentRepository,
      PhotoFeedPostRepository postRepository,
      CommunityProfileReader profileReader) {
    super(commentRepository, profileReader);
    this.commentRepository = commentRepository;
    this.postRepository = postRepository;
  }

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.PHOTO_FEED_COMMENT;
  }

  @Override
  Optional<Comment> findForUpdate(Long id) {
    return commentRepository.findByIdForUpdate(id);
  }

  @Override
  ContentStatus statusOf(Comment comment) {
    return comment.getStatus();
  }

  @Override
  void setStatus(Comment comment, ContentStatus status) {
    comment.setStatus(status);
  }

  @Override
  Long authorIdOf(Comment comment) {
    return comment.getAuthorAccountId();
  }

  @Override
  String textOf(Comment comment) {
    return comment.getContent();
  }

  @Override
  Map<Long, List<URI>> imagesOf(List<Comment> comments) {
    return Map.of();
  }

  @Override
  Map<Long, ModerationContextResponse> contextsOf(List<Comment> comments) {
    Map<Long, PhotoFeedPost> posts =
        postRepository
            .findAllById(
                comments.stream().map(Comment::getPhotoFeedPostId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(PhotoFeedPost::getId, Function.identity()));
    return comments.stream()
        .collect(
            Collectors.toMap(
                Comment::getId,
                comment -> {
                  String caption = posts.get(comment.getPhotoFeedPostId()).getCaption();
                  return new ModerationContextResponse(
                      comment.getPhotoFeedPostId(),
                      caption == null ? null : TextUtils.excerpt(caption, POST_EXCERPT_LENGTH),
                      null,
                      null,
                      null,
                      null,
                      null,
                      null);
                }));
  }
}
