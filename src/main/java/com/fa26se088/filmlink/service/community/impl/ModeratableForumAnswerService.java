package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.repository.community.ForumAnswerRepository;
import com.fa26se088.filmlink.repository.community.ForumThreadRepository;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** UC50: câu trả lời của Forum; ngữ cảnh là thread chứa câu trả lời. */
@Service
class ModeratableForumAnswerService extends AbstractModeratableContentService<ForumAnswer> {

  private final ForumAnswerRepository answerRepository;
  private final ForumThreadRepository threadRepository;

  ModeratableForumAnswerService(
      ForumAnswerRepository answerRepository,
      ForumThreadRepository threadRepository,
      CommunityProfileReader profileReader) {
    super(answerRepository, profileReader);
    this.answerRepository = answerRepository;
    this.threadRepository = threadRepository;
  }

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.FORUM_ANSWER;
  }

  @Override
  Optional<ForumAnswer> findForUpdate(Long id) {
    return answerRepository.findByIdForUpdate(id);
  }

  @Override
  ContentStatus statusOf(ForumAnswer answer) {
    return answer.getStatus();
  }

  @Override
  void setStatus(ForumAnswer answer, ContentStatus status) {
    answer.setStatus(status);
  }

  @Override
  Long authorIdOf(ForumAnswer answer) {
    return answer.getAuthorAccountId();
  }

  @Override
  String textOf(ForumAnswer answer) {
    return answer.getContent();
  }

  @Override
  Map<Long, List<URI>> imagesOf(List<ForumAnswer> answers) {
    return Map.of();
  }

  @Override
  Map<Long, ModerationContextResponse> contextsOf(List<ForumAnswer> answers) {
    Map<Long, String> threadTitles =
        threadRepository
            .findAllById(
                answers.stream().map(ForumAnswer::getForumThreadId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(ForumThread::getId, ForumThread::getTitle));
    return answers.stream()
        .collect(
            Collectors.toMap(
                ForumAnswer::getId,
                answer ->
                    new ModerationContextResponse(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        answer.getForumThreadId(),
                        threadTitles.get(answer.getForumThreadId()))));
  }
}
