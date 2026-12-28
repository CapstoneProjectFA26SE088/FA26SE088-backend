package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

/**
 * UC39: bình luận bài Photo Feed ({@link CommentServiceImpl#create}, Report 5: Func131), sửa và gỡ
 * bình luận. Mọi dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CommentServiceImplTest {

  private static final long ACCOUNT_ID = 20L;
  private static final long POST_ID = 200L;
  private static final long POST_AUTHOR_ID = 10L;
  private static final long COMMENT_ID = 300L;

  @Mock private CommentRepository commentRepository;
  @Mock private PhotoFeedPostRepository postRepository;
  @Mock private CommunityProfileReader profileReader;
  @Mock private PhotoFeedMapper photoFeedMapper;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private CommentServiceImpl service;
  private PhotoFeedPost post;

  @BeforeEach
  void setUp() {
    service =
        new CommentServiceImpl(
            commentRepository,
            postRepository,
            profileReader,
            photoFeedMapper,
            auditLogService,
            eventPublisher);
    post = new PhotoFeedPost();
    post.setAuthorAccountId(POST_AUTHOR_ID);
    when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post));
    when(profileReader.isActive(POST_AUTHOR_ID)).thenReturn(true);
    when(profileReader.findAuthors(Set.of(ACCOUNT_ID)))
        .thenReturn(
            Map.of(
                ACCOUNT_ID,
                new AuthorProfile(
                    ACCOUNT_ID, "Test Commenter", null, UserAccountRole.PHOTOGRAPHER, true)));
  }

  @Test
  @DisplayName("Func131-UTCID01 create saves a comment on a visible post and returns it")
  void create_visiblePost_savesComment() {
    Instant createdAt = Instant.parse("2026-12-23T03:00:00Z");
    FeedCommentResponse mapped =
        new FeedCommentResponse(300L, null, "Ảnh đẹp quá!", createdAt, createdAt, true, true);
    FeedAuthorResponse author =
        new FeedAuthorResponse(ACCOUNT_ID, "Test Commenter", null, UserAccountRole.PHOTOGRAPHER);
    when(photoFeedMapper.toCommentResponse(
            any(Comment.class), eq(author), eq(POST_AUTHOR_ID), eq(ACCOUNT_ID)))
        .thenReturn(mapped);

    FeedCommentResponse response = create("Ảnh đẹp quá!");

    Comment saved = savedComment();
    assertThat(saved.getPhotoFeedPostId()).isEqualTo(POST_ID);
    assertThat(saved.getAuthorAccountId()).isEqualTo(ACCOUNT_ID);
    assertThat(saved.getContent()).isEqualTo("Ảnh đẹp quá!");
    assertThat(saved.getStatus()).isEqualTo(ContentStatus.VISIBLE);
    assertThat(response).isEqualTo(mapped);
  }

  @Test
  @DisplayName("Func131-UTCID02 create trims a 1 character comment before saving")
  void create_oneCharacterComment_isTrimmed() {
    create("  a \n");

    assertThat(savedComment().getContent()).isEqualTo("a");
  }

  @Test
  @DisplayName("Func131-UTCID03 create keeps a 1000 character comment intact")
  void create_thousandCharacterComment_isKept() {
    create("a".repeat(1000));

    assertThat(savedComment().getContent()).hasSize(1000);
  }

  @Test
  @DisplayName("Func131-UTCID04 create on a post that does not exist is RESOURCE_NOT_FOUND")
  void create_postMissing_isNotFound() {
    when(postRepository.findById(POST_ID)).thenReturn(Optional.empty());

    assertRefused(ErrorCode.RESOURCE_NOT_FOUND);
  }

  @Test
  @DisplayName("Func131-UTCID05 create on a hidden post is FEED_POST_NOT_VISIBLE")
  void create_hiddenPost_isRefused() {
    post.setStatus(ContentStatus.HIDDEN);

    assertRefused(ErrorCode.FEED_POST_NOT_VISIBLE);
  }

  @Test
  @DisplayName("Func131-UTCID06 create on a removed post is FEED_POST_NOT_VISIBLE")
  void create_removedPost_isRefused() {
    post.setStatus(ContentStatus.REMOVED);

    assertRefused(ErrorCode.FEED_POST_NOT_VISIBLE);
  }

  @Test
  @DisplayName("UC39, BR-36 create on a post whose author is locked is FEED_POST_NOT_VISIBLE")
  void create_lockedPostAuthor_isRefused() {
    when(profileReader.isActive(POST_AUTHOR_ID)).thenReturn(false);

    assertRefused(ErrorCode.FEED_POST_NOT_VISIBLE);
  }

  @Test
  @DisplayName("UC39 update by the author trims and saves the new content")
  void update_byAuthor_savesContent() {
    Comment comment = storedComment(ContentStatus.VISIBLE);

    service.update(ACCOUNT_ID, COMMENT_ID, new CreateFeedCommentRequest("  Mới \n"));

    assertThat(savedComment()).isSameAs(comment);
    assertThat(comment.getContent()).isEqualTo("Mới");
    verifyNoInteractions(auditLogService);
  }

  @Test
  @DisplayName("UC39 update by the post author is RESOURCE_NOT_FOUND")
  void update_byPostAuthor_isNotFound() {
    assertUpdateRefused(
        POST_AUTHOR_ID, storedComment(ContentStatus.VISIBLE), ErrorCode.RESOURCE_NOT_FOUND);
  }

  @ParameterizedTest
  @EnumSource(
      value = ContentStatus.class,
      names = {"HIDDEN", "REMOVED"})
  @DisplayName("UC39 update of a hidden or removed comment is FEED_COMMENT_NOT_VISIBLE")
  void update_invisibleComment_isRefused(ContentStatus status) {
    assertUpdateRefused(ACCOUNT_ID, storedComment(status), ErrorCode.FEED_COMMENT_NOT_VISIBLE);
  }

  @Test
  @DisplayName("UC39 update of a comment on a hidden post is FEED_POST_NOT_VISIBLE")
  void update_hiddenPost_isRefused() {
    post.setStatus(ContentStatus.HIDDEN);

    assertUpdateRefused(
        ACCOUNT_ID, storedComment(ContentStatus.VISIBLE), ErrorCode.FEED_POST_NOT_VISIBLE);
  }

  @Test
  @DisplayName("UC39, BR-36 update on a post whose author is locked is FEED_POST_NOT_VISIBLE")
  void update_lockedPostAuthor_isRefused() {
    when(profileReader.isActive(POST_AUTHOR_ID)).thenReturn(false);

    assertUpdateRefused(
        ACCOUNT_ID, storedComment(ContentStatus.VISIBLE), ErrorCode.FEED_POST_NOT_VISIBLE);
  }

  @Test
  @DisplayName("UC39 remove by the author is not audited")
  void remove_byAuthor_isNotAudited() {
    Comment comment = storedComment(ContentStatus.VISIBLE);

    service.remove(ACCOUNT_ID, COMMENT_ID);

    assertThat(comment.getStatus()).isEqualTo(ContentStatus.REMOVED);
    verifyNoInteractions(auditLogService);
  }

  @Test
  @DisplayName("UC39 remove by the post author is audited once with the status before and after")
  void remove_byPostAuthor_isAudited() {
    Comment comment = storedComment(ContentStatus.VISIBLE);

    service.remove(POST_AUTHOR_ID, COMMENT_ID);
    service.remove(POST_AUTHOR_ID, COMMENT_ID);

    assertThat(comment.getStatus()).isEqualTo(ContentStatus.REMOVED);
    verify(auditLogService)
        .recordSuccess(
            new AuditEntry(
                AuditAction.FEED_COMMENT_REMOVED,
                AuditTargetType.PHOTO_FEED_COMMENT,
                COMMENT_ID,
                null,
                Map.of("status", "VISIBLE"),
                Map.of("status", "REMOVED")));
  }

  @Test
  @DisplayName("UC39 remove by anyone else is RESOURCE_NOT_FOUND")
  void remove_byStranger_isNotFound() {
    Comment comment = storedComment(ContentStatus.VISIBLE);

    assertThatThrownBy(() -> service.remove(99L, COMMENT_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    assertThat(comment.getStatus()).isEqualTo(ContentStatus.VISIBLE);
    verifyNoInteractions(auditLogService);
  }

  // --- helpers ---

  /** Bình luận của {@code ACCOUNT_ID}; sửa và gỡ phải đọc bằng khoá ghi. */
  private Comment storedComment(ContentStatus status) {
    Comment comment = new Comment();
    comment.setPhotoFeedPostId(POST_ID);
    comment.setAuthorAccountId(ACCOUNT_ID);
    comment.setContent("Cũ");
    comment.setStatus(status);
    when(commentRepository.findByIdForUpdate(COMMENT_ID)).thenReturn(Optional.of(comment));
    return comment;
  }

  private void assertUpdateRefused(long callerId, Comment comment, ErrorCode expected) {
    assertThatThrownBy(
            () -> service.update(callerId, COMMENT_ID, new CreateFeedCommentRequest("Mới")))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    assertThat(comment.getContent()).isEqualTo("Cũ");
    verify(commentRepository, never()).saveAndFlush(any());
  }

  private FeedCommentResponse create(String content) {
    return service.create(ACCOUNT_ID, POST_ID, new CreateFeedCommentRequest(content));
  }

  private Comment savedComment() {
    ArgumentCaptor<Comment> comment = ArgumentCaptor.forClass(Comment.class);
    verify(commentRepository).saveAndFlush(comment.capture());
    return comment.getValue();
  }

  /** Mọi case A dùng helper này: đúng mã lỗi và không ghi gì (bình luận, bài đăng). */
  private void assertRefused(ErrorCode expected) {
    assertThatThrownBy(() -> create("Ảnh đẹp quá!"))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    verifyNoInteractions(commentRepository);
    verify(postRepository, never()).save(any());
    verify(postRepository, never()).saveAndFlush(any());
  }
}
