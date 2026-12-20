package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.repository.community.ForumThreadRepository;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** UC50: thread của Forum; ẩn thread thì câu trả lời ẩn theo khi đọc. */
@Service
class ModeratableForumThreadService extends AbstractModeratableContentService<ForumThread> {

  private static final ModerationContextResponse NO_CONTEXT =
      new ModerationContextResponse(null, null, null, null, null, null, null, null);

  private final ForumThreadRepository threadRepository;

  ModeratableForumThreadService(
      ForumThreadRepository threadRepository, CommunityProfileReader profileReader) {
    super(threadRepository, profileReader);
    this.threadRepository = threadRepository;
  }

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.FORUM_THREAD;
  }

  @Override
  Optional<ForumThread> findForUpdate(Long id) {
    return threadRepository.findByIdForUpdate(id);
  }

  @Override
  ContentStatus statusOf(ForumThread thread) {
    return thread.getStatus();
  }

  @Override
  void setStatus(ForumThread thread, ContentStatus status) {
    thread.setStatus(status);
  }

  @Override
  Long authorIdOf(ForumThread thread) {
    return thread.getAuthorAccountId();
  }

  @Override
  String textOf(ForumThread thread) {
    return thread.getTitle() + "\n\n" + thread.getContent();
  }

  @Override
  Map<Long, List<URI>> imagesOf(List<ForumThread> threads) {
    return Map.of();
  }

  @Override
  Map<Long, ModerationContextResponse> contextsOf(List<ForumThread> threads) {
    return threads.stream().collect(Collectors.toMap(ForumThread::getId, thread -> NO_CONTEXT));
  }
}
