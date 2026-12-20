package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.LockForumThreadRequest;
import com.fa26se088.filmlink.dto.community.request.SaveForumThreadRequest;
import com.fa26se088.filmlink.dto.community.response.ForumAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadSummaryResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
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
import com.fa26se088.filmlink.service.community.ForumThreadService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.utils.PageableUtils;
import com.fa26se088.filmlink.utils.TextUtils;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ForumThreadServiceImpl implements ForumThreadService {

  private static final int MIN_TITLE_LENGTH = 10;
  private static final int MIN_REASON_LENGTH = 10;
  private static final int MIN_QUERY_LENGTH = 2;
  private static final int MAX_QUERY_LENGTH = 100;

  /** Thông báo cắt ở 500 ký tự: rút tiêu đề để lý do khoá (tối đa 300) không bị mất. */
  private static final int NOTIFIED_TITLE_LENGTH = 100;

  private final ForumThreadRepository threadRepository;
  private final ForumAnswerRepository answerRepository;
  private final ForumAuthorReader authorReader;
  private final ForumMapper forumMapper;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  // ---------------------------------------------------------------- đọc

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ForumThreadSummaryResponse> getThreads(
      ForumTopic topic, boolean unansweredOnly, String query, Pageable pageable) {
    return toPage(
        threadRepository.search(
            ContentStatus.VISIBLE,
            topic,
            titlePattern(query),
            unansweredOnly,
            PageableUtils.unsorted(pageable)),
        false);
  }

  @Override
  @Transactional(readOnly = true)
  public ForumThreadResponse getThread(Long viewerId, Long threadId) {
    return threadRepository
        .findByIdAndStatus(threadId, ContentStatus.VISIBLE)
        .map(thread -> toDetail(thread, viewerId))
        .orElseThrow(ForumErrors::threadNotFound);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ForumThreadSummaryResponse> getMyThreads(Long accountId, Pageable pageable) {
    return toPage(
        threadRepository.findByAuthor(
            accountId, ContentStatus.REMOVED, PageableUtils.unsorted(pageable)),
        true);
  }

  // ---------------------------------------------------------------- tác giả

  @Override
  @Transactional
  public ForumThreadResponse create(Long accountId, SaveForumThreadRequest request) {
    ForumThread thread = new ForumThread();
    thread.setAuthorAccountId(accountId);
    return save(thread, request);
  }

  @Override
  @Transactional
  public ForumThreadResponse update(
      Long accountId, Long threadId, SaveForumThreadRequest request) {
    ForumThread thread = requireOwnThread(accountId, threadId);
    if (thread.getStatus() == ContentStatus.REMOVED) {
      throw ForumErrors.threadNotFound();
    }
    if (thread.getStatus() == ContentStatus.HIDDEN) {
      throw ForumErrors.contentHidden("Chủ đề đang bị ẩn, không chỉnh sửa được.");
    }
    if (thread.isLocked()) {
      throw ForumErrors.threadLocked();
    }
    return save(thread, request);
  }

  /** CR-15: gỡ bằng cách đổi trạng thái; câu trả lời giữ nguyên trạng thái, chỉ ẩn khi đọc. */
  @Override
  @Transactional
  public void remove(Long accountId, Long threadId) {
    requireOwnThread(accountId, threadId).setStatus(ContentStatus.REMOVED);
  }

  /**
   * UC41: câu trả lời phải thuộc thread, đang hiển thị và không phải của chính tác giả thread. Chọn
   * lại câu đang được chọn thì không đổi gì và không báo lần nữa.
   */
  @Override
  @Transactional
  public ForumThreadResponse acceptAnswer(Long accountId, Long threadId, Long answerId) {
    ForumThread thread = requireOwnVisibleThread(accountId, threadId);
    ForumAnswer answer =
        answerRepository
            .findByIdForUpdate(answerId)
            .filter(found -> found.getForumThreadId().equals(threadId))
            .filter(found -> found.getStatus() == ContentStatus.VISIBLE)
            .filter(found -> !found.getAuthorAccountId().equals(accountId))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.FORUM_ANSWER_NOT_ACCEPTABLE,
                        "Chỉ chọn được câu trả lời đang hiển thị của người khác trong chủ đề"
                            + " này."));
    if (answerId.equals(thread.getAcceptedAnswerId())) {
      return toDetail(thread, accountId);
    }
    threadRepository.updateAcceptedAnswer(threadId, answerId);
    notify(
        answer.getAuthorAccountId(),
        "Câu trả lời của bạn được chọn là hay nhất",
        "Tác giả chủ đề \"" + thread.getTitle() + "\" đã chọn câu trả lời của bạn là hay nhất.");
    return reload(threadId, accountId);
  }

  @Override
  @Transactional
  public ForumThreadResponse clearAcceptedAnswer(Long accountId, Long threadId) {
    requireOwnVisibleThread(accountId, threadId);
    threadRepository.updateAcceptedAnswer(threadId, null);
    return reload(threadId, accountId);
  }

  // ---------------------------------------------------------------- Moderator

  /** BR-15, BR-32: khoá thread, ghi audit kèm lý do và báo tác giả. */
  @Override
  @Transactional
  public ForumThreadResponse lock(
      Long moderatorId, Long threadId, LockForumThreadRequest request) {
    if (TextUtils.length(request.reason()) < MIN_REASON_LENGTH) {
      throw CommunityErrors.field("reason", "Lý do khoá từ 10 tới 300 ký tự.");
    }
    ForumThread thread = requireThreadForUpdate(threadId);
    if (thread.isLocked()) {
      throw lockInvalid("Chủ đề này đã bị khoá.");
    }
    Instant lockedAt = clock.instant();
    threadRepository.updateLock(threadId, lockedAt, moderatorId);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.FORUM_THREAD_LOCKED,
            AuditTargetType.FORUM_THREAD,
            threadId,
            request.reason(),
            Map.of("locked", false),
            Map.of("locked", true, "lockedAt", lockedAt.toString())));
    notify(
        thread.getAuthorAccountId(),
        "Chủ đề của bạn đã bị khoá",
        "Chủ đề \""
            + TextUtils.excerpt(thread.getTitle(), NOTIFIED_TITLE_LENGTH)
            + "\" đã bị khoá. Lý do: "
            + request.reason());
    return reload(threadId, moderatorId);
  }

  @Override
  @Transactional
  public ForumThreadResponse unlock(Long moderatorId, Long threadId) {
    ForumThread thread = requireThreadForUpdate(threadId);
    if (!thread.isLocked()) {
      throw lockInvalid("Chủ đề này chưa bị khoá.");
    }
    threadRepository.updateLock(threadId, null, null);
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.FORUM_THREAD_UNLOCKED,
            AuditTargetType.FORUM_THREAD,
            threadId,
            null,
            Map.of("locked", true, "lockedAt", thread.getLockedAt().toString()),
            Map.of("locked", false)));
    notify(
        thread.getAuthorAccountId(),
        "Chủ đề của bạn đã được mở khoá",
        "Chủ đề \"" + thread.getTitle() + "\" đã được mở khoá, mọi người có thể trả lời tiếp.");
    return reload(threadId, moderatorId);
  }

  // ---------------------------------------------------------------- hỗ trợ

  private ForumThreadResponse save(ForumThread thread, SaveForumThreadRequest request) {
    if (TextUtils.length(request.title()) < MIN_TITLE_LENGTH) {
      throw CommunityErrors.field("title", "Tiêu đề từ 10 tới 200 ký tự.");
    }
    thread.setTitle(request.title());
    thread.setContent(request.content());
    thread.setTopic(request.topic());
    threadRepository.saveAndFlush(thread);
    return toDetail(thread, thread.getAuthorAccountId());
  }

  private ForumThread requireThreadForUpdate(Long threadId) {
    return threadRepository.findByIdForUpdate(threadId).orElseThrow(ForumErrors::threadNotFound);
  }

  private ForumThread requireOwnThread(Long accountId, Long threadId) {
    ForumThread thread = requireThreadForUpdate(threadId);
    if (!Objects.equals(thread.getAuthorAccountId(), accountId)) {
      throw ForumErrors.threadNotFound();
    }
    return thread;
  }

  private ForumThread requireOwnVisibleThread(Long accountId, Long threadId) {
    ForumThread thread = requireOwnThread(accountId, threadId);
    if (thread.getStatus() != ContentStatus.VISIBLE) {
      throw ForumErrors.threadNotFound();
    }
    return thread;
  }

  private void notify(Long accountId, String title, String body) {
    eventPublisher.publishEvent(
        new NotificationEvent(accountId, NotificationType.COMMUNITY, title, body, null));
  }

  private ForumThreadResponse reload(Long threadId, Long viewerId) {
    return toDetail(threadRepository.findById(threadId).orElseThrow(), viewerId);
  }

  private ForumThreadResponse toDetail(ForumThread thread, Long viewerId) {
    Long authorId = thread.getAuthorAccountId();
    AnswerStats stats = findStats(List.of(thread)).get(thread.getId());
    return forumMapper.toDetail(
        thread,
        authorReader.findAll(List.of(authorId)).get(authorId),
        stats == null ? 0 : stats.getAnswerCount(),
        stats == null ? null : stats.getAcceptedAnswerId(),
        stats == null ? null : stats.getLastAnswerAt(),
        viewerId);
  }

  /** Nạp tác giả và số liệu câu trả lời một lần cho cả trang. */
  private PageResponse<ForumThreadSummaryResponse> toPage(
      Page<ForumThread> page, boolean withStatus) {
    Map<Long, ForumAuthorResponse> authors =
        authorReader.findAll(
            page.getContent().stream()
                .map(ForumThread::getAuthorAccountId)
                .collect(Collectors.toSet()));
    Map<Long, AnswerStats> statsByThread = findStats(page.getContent());
    return PageResponse.from(
        page,
        thread -> {
          AnswerStats stats = statsByThread.get(thread.getId());
          return forumMapper.toSummary(
              thread,
              authors.get(thread.getAuthorAccountId()),
              stats == null ? 0 : stats.getAnswerCount(),
              stats == null ? null : stats.getAcceptedAnswerId(),
              stats == null ? null : stats.getLastAnswerAt(),
              withStatus);
        });
  }

  private Map<Long, AnswerStats> findStats(List<ForumThread> threads) {
    if (threads.isEmpty()) {
      return Map.of();
    }
    return answerRepository
        .findStats(threads.stream().map(ForumThread::getId).toList(), ContentStatus.VISIBLE)
        .stream()
        .collect(Collectors.toMap(AnswerStats::getThreadId, Function.identity()));
  }

  private static String titlePattern(String query) {
    if (query == null || query.isBlank()) {
      return "%";
    }
    String keyword = query.strip();
    int length = TextUtils.length(keyword);
    if (length < MIN_QUERY_LENGTH || length > MAX_QUERY_LENGTH || keyword.indexOf('\0') >= 0) {
      throw CommunityErrors.field("q", "Từ khoá từ 2 tới 100 ký tự, không có ký tự ẩn.");
    }
    String escaped =
        keyword
            .toLowerCase(Locale.ROOT)
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_");
    return "%" + escaped + "%";
  }

  private static BusinessException lockInvalid(String message) {
    return new BusinessException(ErrorCode.FORUM_THREAD_LOCK_INVALID, message);
  }
}
