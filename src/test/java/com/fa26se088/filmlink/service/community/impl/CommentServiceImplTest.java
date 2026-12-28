package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.community.request.CreateFeedCommentRequest;
import com.fa26se088.filmlink.dto.community.response.FeedAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.FeedCommentResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.Comment;
import com.fa26se088.filmlink.entity.community.PhotoFeedPost;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.PhotoFeedMapper;
import com.fa26se088.filmlink.repository.community.CommentRepository;
import com.fa26se088.filmlink.repository.community.PhotoFeedPostRepository;
import com.fa26se088.filmlink.service.community.impl.CommunityProfileReader.AuthorProfile;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * UC39: bình luận bài Photo Feed ({@link CommentServiceImpl#create}). Report 5: Func131. Mọi
 * dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CommentServiceImplTest {

  private static final long ACCOUNT_ID = 20L;
  private static final long POST_ID = 200L;

  @Mock private CommentRepository commentRepository;
  @Mock private PhotoFeedPostRepository postRepository;
  @Mock private CommunityProfileReader profileReader;
  @Mock private PhotoFeedMapper photoFeedMapper;

  private CommentServiceImpl service;
  private PhotoFeedPost post;

  @BeforeEach
  void setUp() {
    service =
        new CommentServiceImpl(commentRepository, postRepository, profileReader, photoFeedMapper);
    post = new PhotoFeedPost();
    post.setAuthorAccountId(10L);
    when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post));
    when(profileReader.findAuthors(Set.of(ACCOUNT_ID)))
        .thenReturn(
            Map.of(
                ACCOUNT_ID,
                new AuthorProfile(
                    ACCOUNT_ID, "Test Commenter", null, UserAccountRole.PHOTOGRAPHER)));
  }

  @Test
  @DisplayName("Func131-UTCID01 create saves a comment on a visible post and returns it")
  void create_visiblePost_savesComment() {
    FeedCommentResponse mapped =
        new FeedCommentResponse(
            300L, null, "Ảnh đẹp quá!", Instant.parse("2026-12-23T03:00:00Z"), true);
    FeedAuthorResponse author =
        new FeedAuthorResponse(ACCOUNT_ID, "Test Commenter", null, UserAccountRole.PHOTOGRAPHER);
    when(photoFeedMapper.toCommentResponse(any(Comment.class), eq(author), eq(ACCOUNT_ID)))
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

  // --- helpers ---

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
