package com.fa26se088.filmlink.mapper.community;

import com.fa26se088.filmlink.dto.community.response.ForumAnswerResponse;
import com.fa26se088.filmlink.dto.community.response.ForumAuthorResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadSummaryResponse;
import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.utils.TextUtils;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Chuyển thread và câu trả lời của Forum sang response DTO (viết tay, không MapStruct). */
@Component
public class ForumMapper {

  private static final int EXCERPT_LENGTH = 200;

  /**
   * @param acceptedAnswerId null khi chưa có câu hay nhất đang hiển thị
   * @param withStatus kèm trạng thái, chỉ dùng cho danh sách của chính tác giả
   */
  public ForumThreadSummaryResponse toSummary(
      ForumThread thread,
      ForumAuthorResponse author,
      long answerCount,
      Long acceptedAnswerId,
      Instant lastAnswerAt,
      boolean withStatus) {
    return new ForumThreadSummaryResponse(
        thread.getId(),
        thread.getTitle(),
        thread.getTopic(),
        TextUtils.excerpt(thread.getContent(), EXCERPT_LENGTH),
        author,
        answerCount,
        acceptedAnswerId != null,
        thread.isLocked(),
        thread.getCreatedAt(),
        lastAnswerAt,
        withStatus ? thread.getStatus() : null);
  }

  /** {@code viewerId} null khi người gọi không đăng nhập. */
  public ForumThreadResponse toDetail(
      ForumThread thread,
      ForumAuthorResponse author,
      long answerCount,
      Long acceptedAnswerId,
      Instant lastAnswerAt,
      Long viewerId) {
    boolean isAuthor = Objects.equals(thread.getAuthorAccountId(), viewerId);
    return new ForumThreadResponse(
        thread.getId(),
        thread.getTitle(),
        thread.getTopic(),
        TextUtils.excerpt(thread.getContent(), EXCERPT_LENGTH),
        thread.getContent(),
        author,
        answerCount,
        acceptedAnswerId != null,
        acceptedAnswerId,
        thread.isLocked(),
        thread.getLockedAt(),
        thread.getCreatedAt(),
        thread.getUpdatedAt(),
        lastAnswerAt,
        isAuthor && thread.getStatus() == ContentStatus.VISIBLE && !thread.isLocked(),
        isAuthor);
  }

  /** {@code viewerId} null khi người gọi không đăng nhập. */
  public ForumAnswerResponse toAnswer(
      ForumAnswer answer, ForumThread thread, ForumAuthorResponse author, Long viewerId) {
    boolean isAuthor = Objects.equals(answer.getAuthorAccountId(), viewerId);
    return new ForumAnswerResponse(
        answer.getId(),
        author,
        answer.getContent(),
        Objects.equals(answer.getId(), thread.getAcceptedAnswerId()),
        answer.getCreatedAt(),
        answer.getUpdatedAt(),
        isAuthor && !thread.isLocked(),
        isAuthor);
  }
}
