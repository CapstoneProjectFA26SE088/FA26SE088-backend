package com.fa26se088.filmlink.service.community.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.community.ForumMapper;
import com.fa26se088.filmlink.repository.community.ForumAnswerRepository;
import com.fa26se088.filmlink.repository.community.ForumAnswerRepository.AnswerStats;
import com.fa26se088.filmlink.repository.community.ForumThreadRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.util.List;
import java.util.Map;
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
 * UC41: tác giả thread chọn câu trả lời hay nhất ({@link ForumThreadServiceImpl#acceptAnswer}).
 * Report 5: Func115. Repository, reader và event publisher đều là mock.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ForumThreadServiceImplTest {

  private static final long AUTHOR_ID = 10L;
  private static final long OTHER_USER_ID = 20L;
  private static final long THREAD_ID = 100L;
  private static final long ANSWER_ID = 500L;
  private static final long PREVIOUS_ANSWER_ID = 400L;

  @Mock private ForumThreadRepository threadRepository;
  @Mock private ForumAnswerRepository answerRepository;
  @Mock private ForumAuthorReader authorReader;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private Clock clock;

  private ForumThreadServiceImpl service;
  private ForumThread thread;

  @BeforeEach
  void setUp() {
    service =
        new ForumThreadServiceImpl(
            threadRepository,
            answerRepository,
            authorReader,
            new ForumMapper(),
            auditLogService,
            eventPublisher,
            clock);
    thread = thread(AUTHOR_ID, ContentStatus.VISIBLE);
    when(threadRepository.findByIdForUpdate(THREAD_ID)).thenReturn(Optional.of(thread));
    when(threadRepository.findById(THREAD_ID)).thenReturn(Optional.of(thread));
    when(authorReader.findAll(anyCollection())).thenReturn(Map.of());
  }

  @Test
  @DisplayName("Func115-UTCID01 acceptAnswer saves the answer and notifies its author")
  void acceptAnswer_success_updatesAndNotifies() {
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);
    givenStatsAfterAccept(ANSWER_ID);

    ForumThreadResponse response = service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID);

    verify(threadRepository).updateAcceptedAnswer(THREAD_ID, ANSWER_ID);
    ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
    verify(eventPublisher).publishEvent(event.capture());
    assertThat(event.getValue().accountId()).isEqualTo(OTHER_USER_ID);
    assertThat(event.getValue().type()).isEqualTo(NotificationType.COMMUNITY);
    assertThat(event.getValue().title()).isEqualTo("Câu trả lời của bạn được chọn là hay nhất");
    assertThat(event.getValue().body()).contains("\"Hỏi về Portra 400 khi chụp đêm\"");
    assertThat(response.id()).isEqualTo(THREAD_ID);
    assertThat(response.acceptedAnswerId()).isEqualTo(ANSWER_ID);
  }

  @Test
  @DisplayName("Func115-UTCID02 acceptAnswer replaces a previously accepted answer")
  void acceptAnswer_replacesPreviousAnswer() {
    ReflectionTestUtils.setField(thread, "acceptedAnswerId", PREVIOUS_ANSWER_ID);
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);
    givenStatsAfterAccept(ANSWER_ID);

    ForumThreadResponse response = service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID);

    verify(threadRepository).updateAcceptedAnswer(THREAD_ID, ANSWER_ID);
    verify(eventPublisher).publishEvent(any(NotificationEvent.class));
    assertThat(response.acceptedAnswerId()).isEqualTo(ANSWER_ID);
  }

  @Test
  @DisplayName("Func115-UTCID03 acceptAnswer of the already accepted answer changes nothing")
  void acceptAnswer_sameAnswerAgain_isNoOp() {
    ReflectionTestUtils.setField(thread, "acceptedAnswerId", ANSWER_ID);
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);
    givenStatsAfterAccept(ANSWER_ID);

    ForumThreadResponse response = service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID);

    verify(threadRepository, never()).updateAcceptedAnswer(anyLong(), any());
    verify(eventPublisher, never()).publishEvent(any());
    assertThat(response.acceptedAnswerId()).isEqualTo(ANSWER_ID);
  }

  @Test
  @DisplayName("Func115-UTCID04 acceptAnswer by a user who is not the thread author is 404")
  void acceptAnswer_notThreadAuthor_throwsThreadNotFound() {
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(OTHER_USER_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func115-UTCID05 acceptAnswer on a thread that does not exist is 404")
  void acceptAnswer_threadMissing_throwsThreadNotFound() {
    when(threadRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, 999L, ANSWER_ID), ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func115-UTCID06 acceptAnswer on a thread hidden by a Moderator is 404")
  void acceptAnswer_hiddenThread_throwsThreadNotFound() {
    thread.setStatus(ContentStatus.HIDDEN);
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  @Test
  @DisplayName("Func115-UTCID07 acceptAnswer of an answer from another thread is refused")
  void acceptAnswer_answerOfOtherThread_throwsNotAcceptable() {
    givenAnswer(ANSWER_ID, 101L, OTHER_USER_ID, ContentStatus.VISIBLE);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_ANSWER_NOT_ACCEPTABLE);
  }

  @Test
  @DisplayName("Func115-UTCID08 acceptAnswer of a hidden answer is refused")
  void acceptAnswer_hiddenAnswer_throwsNotAcceptable() {
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.HIDDEN);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_ANSWER_NOT_ACCEPTABLE);
  }

  @Test
  @DisplayName("Func115-UTCID09 acceptAnswer of the thread author's own answer is refused")
  void acceptAnswer_ownAnswer_throwsNotAcceptable() {
    givenAnswer(ANSWER_ID, THREAD_ID, AUTHOR_ID, ContentStatus.VISIBLE);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_ANSWER_NOT_ACCEPTABLE);
  }

  @Test
  @DisplayName("Func115-UTCID10 acceptAnswer of an answer that does not exist is refused")
  void acceptAnswer_answerMissing_throwsNotAcceptable() {
    when(answerRepository.findByIdForUpdate(ANSWER_ID)).thenReturn(Optional.empty());

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_ANSWER_NOT_ACCEPTABLE);
  }

  @Test
  @DisplayName("Func115-UTCID11 acceptAnswer on a thread removed by its author is 404")
  void acceptAnswer_removedThread_throwsThreadNotFound() {
    thread.setStatus(ContentStatus.REMOVED);
    givenAnswer(ANSWER_ID, THREAD_ID, OTHER_USER_ID, ContentStatus.VISIBLE);

    assertErrorAndNoChange(
        () -> service.acceptAnswer(AUTHOR_ID, THREAD_ID, ANSWER_ID),
        ErrorCode.FORUM_THREAD_NOT_FOUND);
  }

  // --- helpers ---

  private void assertErrorAndNoChange(Runnable call, ErrorCode expected) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    verify(threadRepository, never()).updateAcceptedAnswer(anyLong(), any());
    verify(eventPublisher, never()).publishEvent(any());
  }

  private void givenAnswer(long id, long threadId, long authorId, ContentStatus status) {
    ForumAnswer answer = new ForumAnswer();
    ReflectionTestUtils.setField(answer, "id", id);
    answer.setForumThreadId(threadId);
    answer.setAuthorAccountId(authorId);
    answer.setContent("Nên push +1 khi chụp đêm.");
    answer.setStatus(status);
    when(answerRepository.findByIdForUpdate(id)).thenReturn(Optional.of(answer));
  }

  /** Số liệu câu trả lời đọc lại sau khi chọn: câu {@code acceptedId} là câu được chọn. */
  private void givenStatsAfterAccept(long acceptedId) {
    AnswerStats stats = mock(AnswerStats.class);
    when(stats.getThreadId()).thenReturn(THREAD_ID);
    when(stats.getAnswerCount()).thenReturn(2L);
    when(stats.getAcceptedAnswerId()).thenReturn(acceptedId);
    when(answerRepository.findStats(eq(List.of(THREAD_ID)), eq(ContentStatus.VISIBLE)))
        .thenReturn(List.of(stats));
  }

  private static ForumThread thread(long authorId, ContentStatus status) {
    ForumThread thread = new ForumThread();
    ReflectionTestUtils.setField(thread, "id", THREAD_ID);
    thread.setAuthorAccountId(authorId);
    thread.setTitle("Hỏi về Portra 400 khi chụp đêm");
    thread.setContent("Nên push bao nhiêu stop khi chụp Portra 400 ban đêm?");
    thread.setTopic(ForumTopic.FILM_STOCK);
    thread.setStatus(status);
    return thread;
  }
}
