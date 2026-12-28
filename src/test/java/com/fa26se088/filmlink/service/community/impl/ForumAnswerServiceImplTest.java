package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.community.request.SaveForumAnswerRequest;
import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.ForumMapper;
import com.fa26se088.filmlink.repository.community.ForumAnswerRepository;
import com.fa26se088.filmlink.repository.community.ForumThreadRepository;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * UC41: trả lời một thread ({@link ForumAnswerServiceImpl#create}). Report 5: Func130. Mọi
 * dependency là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ForumAnswerServiceImplTest {

  private static final long AUTHOR_ID = 10L;
  private static final long OTHER_USER_ID = 20L;
  private static final long THREAD_ID = 100L;
  private static final String CONTENT = "Nên push +1 khi chụp đêm.";

  @Mock private ForumThreadRepository threadRepository;
  @Mock private ForumAnswerRepository answerRepository;
  @Mock private ForumAuthorReader authorReader;
  @Mock private ForumMapper forumMapper;
  @Mock private ApplicationEventPublisher eventPublisher;

  private ForumAnswerServiceImpl service;
  private ForumThread thread;

  @BeforeEach
  void setUp() {
    service =
        new ForumAnswerServiceImpl(
            threadRepository, answerRepository, authorReader, forumMapper, eventPublisher);
    thread = new ForumThread();
    ReflectionTestUtils.setField(thread, "id", THREAD_ID);
    thread.setAuthorAccountId(AUTHOR_ID);
    thread.setTitle("Hỏi về Portra 400 khi chụp đêm");
    when(threadRepository.findByIdForUpdate(THREAD_ID)).thenReturn(Optional.of(thread));
  }

  @Test
  @DisplayName("Func130-UTCID01 create saves the answer and notifies the thread author")
  void create_byOtherUser_savesAndNotifies() {
    create(OTHER_USER_ID, CONTENT);

    ForumAnswer saved = savedAnswer();
    assertThat(saved.getForumThreadId()).isEqualTo(THREAD_ID);
    assertThat(saved.getAuthorAccountId()).isEqualTo(OTHER_USER_ID);
    assertThat(saved.getContent()).isEqualTo(CONTENT);
    assertThat(saved.getStatus()).isEqualTo(ContentStatus.VISIBLE);
    ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher).publishEvent(event.capture());
    assertThat(event.getValue())
        .isEqualTo(
            new NotificationEvent(
                AUTHOR_ID,
                NotificationType.COMMUNITY,
                "Chủ đề của bạn có câu trả lời mới",
                "Chủ đề \"Hỏi về Portra 400 khi chụp đêm\" vừa có câu trả lời mới.",
                null));
  }

  @Test
  @DisplayName("Func130-UTCID02 create on the caller's own thread saves without a notification")
  void create_onOwnThread_doesNotNotify() {
    create(AUTHOR_ID, CONTENT);

    assertThat(savedAnswer().getAuthorAccountId()).isEqualTo(AUTHOR_ID);
    verifyNoInteractions(eventPublisher);
  }

  @Test
  @DisplayName("Func130-UTCID03 create trims a 1 character answer before saving")
  void create_oneCharacterAnswer_isTrimmedAndSaved() {
    create(OTHER_USER_ID, "  a  ");

    assertThat(savedAnswer().getContent()).isEqualTo("a");
  }

  @Test
  @DisplayName("Func130-UTCID04 create on a thread that does not exist is refused")
  void create_threadMissing_isNotFound() {
    when(threadRepository.findByIdForUpdate(THREAD_ID)).thenReturn(Optional.empty());

    assertRefused(ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func130-UTCID05 create on a hidden thread is FORUM_THREAD_NOT_FOUND")
  void create_hiddenThread_isNotFound() {
    thread.setStatus(ContentStatus.HIDDEN);

    assertRefused(ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func130-UTCID06 create on a removed thread is FORUM_THREAD_NOT_FOUND")
  void create_removedThread_isNotFound() {
    thread.setStatus(ContentStatus.REMOVED);

    assertRefused(ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func130-UTCID07 create on a locked thread is FORUM_THREAD_LOCKED")
  void create_lockedThread_isRefused() {
    ReflectionTestUtils.setField(thread, "lockedAt", Instant.parse("2026-12-23T03:00:00Z"));

    assertRefused(ErrorCode.FORUM_THREAD_LOCKED);
  }

  // --- helpers ---

  private void create(long accountId, String content) {
    service.create(accountId, THREAD_ID, new SaveForumAnswerRequest(content));
  }

  private ForumAnswer savedAnswer() {
    ArgumentCaptor<ForumAnswer> answer = ArgumentCaptor.forClass(ForumAnswer.class);
    verify(answerRepository).saveAndFlush(answer.capture());
    return answer.getValue();
  }

  /** Mọi case A dùng helper này: đúng mã lỗi và không ghi gì (câu trả lời, thông báo). */
  private void assertRefused(ErrorCode expected) {
    assertThatThrownBy(() -> create(OTHER_USER_ID, CONTENT))
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    verifyNoInteractions(answerRepository, eventPublisher);
  }
}
