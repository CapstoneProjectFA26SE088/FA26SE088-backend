package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.SaveForumAnswerRequest;
import com.fa26se088.filmlink.dto.community.response.ForumAnswerResponse;
import com.fa26se088.filmlink.dto.community.response.ForumAuthorResponse;
import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.mapper.community.ForumMapper;
import com.fa26se088.filmlink.repository.community.ForumAnswerRepository;
import com.fa26se088.filmlink.repository.community.ForumThreadRepository;
import com.fa26se088.filmlink.service.community.ForumAnswerService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Mọi thao tác ghi khoá dòng thread trước, rồi mới tới dòng câu trả lời, để không deadlock. */
@Service
@RequiredArgsConstructor
public class ForumAnswerServiceImpl implements ForumAnswerService {

  private final ForumThreadRepository threadRepository;
  private final ForumAnswerRepository answerRepository;
  private final ForumAuthorReader authorReader;
  private final ForumMapper forumMapper;
  private final ApplicationEventPublisher eventPublisher;

  /** UC41: thread không hiển thị thì câu trả lời cũng không xem được. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<ForumAnswerResponse> getAnswers(
      Long viewerId, Long threadId, Pageable pageable) {
    ForumThread thread =
        threadRepository
            .findByIdAndStatus(threadId, ContentStatus.VISIBLE)
            .orElseThrow(ForumErrors::threadNotFound);
    Page<ForumAnswer> page =
        answerRepository.findByThread(
            threadId, ContentStatus.VISIBLE, PageableUtils.unsorted(pageable));
    Map<Long, ForumAuthorResponse> authors =
        authorReader.findAll(
            page.getContent().stream()
                .map(ForumAnswer::getAuthorAccountId)
                .collect(Collectors.toSet()));
    return PageResponse.from(
        page,
        answer ->
            forumMapper.toAnswer(
                answer, thread, authors.get(answer.getAuthorAccountId()), viewerId));
  }

  /** UC41: báo tác giả thread, trừ khi tự trả lời thread của mình. */
  @Override
  @Transactional
  public ForumAnswerResponse create(
      Long accountId, Long threadId, SaveForumAnswerRequest request) {
    ForumThread thread =
        threadRepository
            .findByIdForUpdate(threadId)
            .filter(found -> found.getStatus() == ContentStatus.VISIBLE)
            .orElseThrow(ForumErrors::threadNotFound);
    requireUnlocked(thread);
    ForumAnswer answer = new ForumAnswer();
    answer.setForumThreadId(threadId);
    answer.setAuthorAccountId(accountId);
    answer.setContent(request.content());
    answerRepository.saveAndFlush(answer);
    if (!thread.getAuthorAccountId().equals(accountId)) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              thread.getAuthorAccountId(),
              NotificationType.COMMUNITY,
              "Chủ đề của bạn có câu trả lời mới",
              "Chủ đề \"" + thread.getTitle() + "\" vừa có câu trả lời mới.",
              null));
    }
    return toResponse(answer, thread);
  }

  @Override
  @Transactional
  public ForumAnswerResponse update(
      Long accountId, Long answerId, SaveForumAnswerRequest request) {
    ForumThread thread = lockThreadOfOwnAnswer(accountId, answerId);
    ForumAnswer answer = lockAnswer(answerId);
    if (answer.getStatus() == ContentStatus.HIDDEN) {
      throw ForumErrors.contentHidden("Câu trả lời đang bị ẩn, không chỉnh sửa được.");
    }
    if (answer.getStatus() == ContentStatus.REMOVED
        || thread.getStatus() != ContentStatus.VISIBLE) {
      throw ForumErrors.answerNotFound();
    }
    requireUnlocked(thread);
    answer.setContent(request.content());
    answerRepository.saveAndFlush(answer);
    return toResponse(answer, thread);
  }

  /** CR-15: gỡ bằng cách đổi trạng thái; câu đang là hay nhất thì bỏ chọn. */
  @Override
  @Transactional
  public void remove(Long accountId, Long answerId) {
    ForumThread thread = lockThreadOfOwnAnswer(accountId, answerId);
    lockAnswer(answerId).setStatus(ContentStatus.REMOVED);
    if (answerId.equals(thread.getAcceptedAnswerId())) {
      threadRepository.updateAcceptedAnswer(thread.getId(), null);
    }
  }

  private ForumThread lockThreadOfOwnAnswer(Long accountId, Long answerId) {
    return answerRepository
        .findThreadIdOfOwnAnswer(answerId, accountId)
        .flatMap(threadRepository::findByIdForUpdate)
        .orElseThrow(ForumErrors::answerNotFound);
  }

  private ForumAnswer lockAnswer(Long answerId) {
    return answerRepository.findByIdForUpdate(answerId).orElseThrow(ForumErrors::answerNotFound);
  }

  private static void requireUnlocked(ForumThread thread) {
    if (thread.isLocked()) {
      throw ForumErrors.threadLocked();
    }
  }

  private ForumAnswerResponse toResponse(ForumAnswer answer, ForumThread thread) {
    Long authorId = answer.getAuthorAccountId();
    return forumMapper.toAnswer(
        answer, thread, authorReader.findAll(List.of(authorId)).get(authorId), authorId);
  }
}
