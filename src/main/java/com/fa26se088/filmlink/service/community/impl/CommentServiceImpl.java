package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.CommentService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import com.fa26se088.filmlink.service.notification.event.NotificationChannel;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

  private final CommentRepository commentRepository;
  private final PhotoFeedPostRepository postRepository;
  private final CommunityProfileReader profileReader;
  private final PhotoFeedMapper photoFeedMapper;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<FeedCommentResponse> getComments(
      Long viewerId, Long postId, Pageable pageable) {
    PhotoFeedPost post =
        postRepository.findVisibleById(postId).orElseThrow(CommentServiceImpl::postNotFound);
    Page<Comment> page =
        commentRepository.findByPost(
            postId,
            ContentStatus.VISIBLE,
            PageableUtils.unsorted(pageable));
    Map<Long, AuthorProfile> authors =
        profileReader.findAuthors(
            page.getContent().stream()
                .map(Comment::getAuthorAccountId)
                .collect(Collectors.toSet()));
    return PageResponse.from(
        page,
        comment ->
            toResponse(comment, authors.get(comment.getAuthorAccountId()), post, viewerId));
  }

  /** UC04: báo chủ bài có bình luận mới, chỉ trong app; tự bình luận bài của mình thì không báo. */
  @Override
  @Transactional
  public FeedCommentResponse create(
      Long accountId, Long postId, CreateFeedCommentRequest request) {
    PhotoFeedPost post = requireVisiblePost(postId);
    Comment comment = new Comment();
    comment.setPhotoFeedPostId(postId);
    comment.setAuthorAccountId(accountId);
    comment.setContent(request.content().strip());
    commentRepository.saveAndFlush(comment);
    AuthorProfile author = authorOf(comment);
    if (!accountId.equals(post.getAuthorAccountId())) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              post.getAuthorAccountId(),
              NotificationType.COMMUNITY,
              "Bài viết của bạn có bình luận mới",
              author.displayName() + " đã bình luận bài viết của bạn.",
              "/community/posts/" + postId + "#comments",
              NotificationChannel.IN_APP_ONLY,
              null));
    }
    return toResponse(comment, author, post, accountId);
  }

  @Override
  @Transactional
  public FeedCommentResponse update(
      Long accountId, Long commentId, CreateFeedCommentRequest request) {
    Comment comment = lockComment(commentId);
    if (!isAuthor(comment, accountId)) {
      throw commentNotFound();
    }
    if (comment.getStatus() != ContentStatus.VISIBLE) {
      throw new BusinessException(
          ErrorCode.FEED_COMMENT_NOT_VISIBLE, "Bình luận đã bị ẩn hoặc đã gỡ.");
    }
    PhotoFeedPost post = requireVisiblePost(comment.getPhotoFeedPostId());
    comment.setContent(request.content().strip());
    commentRepository.saveAndFlush(comment);
    return toResponse(comment, authorOf(comment), post, accountId);
  }

  /** CR-15: gỡ bằng cách đổi trạng thái. */
  @Override
  @Transactional
  public void remove(Long accountId, Long commentId) {
    Comment comment = lockComment(commentId);
    boolean byAuthor = isAuthor(comment, accountId);
    if (!byAuthor && !isPostAuthor(comment.getPhotoFeedPostId(), accountId)) {
      throw commentNotFound();
    }
    ContentStatus before = comment.getStatus();
    if (before == ContentStatus.REMOVED) {
      return;
    }
    comment.setStatus(ContentStatus.REMOVED);
    if (!byAuthor) {
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.FEED_COMMENT_REMOVED,
              AuditTargetType.PHOTO_FEED_COMMENT,
              commentId,
              null,
              Map.of("status", before.name()),
              Map.of("status", ContentStatus.REMOVED.name())));
    }
  }

  private Comment lockComment(Long commentId) {
    return commentRepository
        .findByIdForUpdate(commentId)
        .orElseThrow(CommentServiceImpl::commentNotFound);
  }

  /** BR-36: tác giả không còn ACTIVE thì bài cũng đang ẩn. */
  private PhotoFeedPost requireVisiblePost(Long postId) {
    PhotoFeedPost post =
        postRepository.findById(postId).orElseThrow(CommentServiceImpl::postNotFound);
    if (post.getStatus() != ContentStatus.VISIBLE
        || !profileReader.isActive(post.getAuthorAccountId())) {
      throw new BusinessException(
          ErrorCode.FEED_POST_NOT_VISIBLE, "Bài viết đã bị ẩn hoặc đã gỡ.");
    }
    return post;
  }

  private static boolean isAuthor(Comment comment, Long accountId) {
    return Objects.equals(comment.getAuthorAccountId(), accountId);
  }

  private boolean isPostAuthor(Long postId, Long accountId) {
    return postRepository
        .findById(postId)
        .filter(post -> Objects.equals(post.getAuthorAccountId(), accountId))
        .isPresent();
  }

  private AuthorProfile authorOf(Comment comment) {
    Long authorId = comment.getAuthorAccountId();
    return profileReader.findAuthors(Set.of(authorId)).get(authorId);
  }

  /** BR-36: người viết không còn ACTIVE thì giữ bình luận và tên, bỏ {@code accountId}. */
  private FeedCommentResponse toResponse(
      Comment comment, AuthorProfile author, PhotoFeedPost post, Long viewerId) {
    return photoFeedMapper.toCommentResponse(
        comment,
        new FeedAuthorResponse(
            author.active() ? author.id() : null,
            author.displayName(),
            author.avatarUrl(),
            author.role()),
        post.getAuthorAccountId(),
        viewerId);
  }

  private static BusinessException postNotFound() {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy bài viết.");
  }

  private static BusinessException commentNotFound() {
    return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy bình luận.");
  }
}
