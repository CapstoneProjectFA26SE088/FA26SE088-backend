package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.ForumAnswer;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ForumAnswerRepository extends JpaRepository<ForumAnswer, Long> {

  /** {@code SELECT ... FOR UPDATE}: tuần tự hoá sửa, gỡ và các quyết định kiểm duyệt (UC50). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from ForumAnswer a where a.id = :id")
  Optional<ForumAnswer> findByIdForUpdate(@Param("id") Long id);

  /**
   * Thread chứa câu trả lời của {@code accountId}. Chỉ đọc id, không nạp entity, để bản nạp sau khi
   * khoá dòng là bản mới nhất.
   */
  @Query(
      "select a.forumThreadId from ForumAnswer a"
          + " where a.id = :id and a.authorAccountId = :accountId")
  Optional<Long> findThreadIdOfOwnAnswer(@Param("id") Long id, @Param("accountId") Long accountId);

  /** UC41: câu trả lời hay nhất đứng đầu, còn lại cũ nhất trước. */
  @Query(
      """
      select a from ForumAnswer a join ForumThread t on t.id = a.forumThreadId
      where a.forumThreadId = :threadId and a.status = :status
      order by case when a.id = t.acceptedAnswerId then 0 else 1 end, a.createdAt asc, a.id asc
      """)
  Page<ForumAnswer> findByThread(
      @Param("threadId") Long threadId, @Param("status") ContentStatus status, Pageable pageable);

  /** Số liệu câu trả lời của nhiều thread; thread chưa có câu trả lời nào thì không có dòng. */
  @Query(
      """
      select a.forumThreadId as threadId, count(a) as answerCount,
             max(a.createdAt) as lastAnswerAt,
             max(case when a.id = t.acceptedAnswerId then a.id end) as acceptedAnswerId
      from ForumAnswer a join ForumThread t on t.id = a.forumThreadId
      where a.forumThreadId in :threadIds and a.status = :status
      group by a.forumThreadId
      """)
  List<AnswerStats> findStats(
      @Param("threadIds") Collection<Long> threadIds, @Param("status") ContentStatus status);

  /** {@code acceptedAnswerId} null khi chưa chọn hoặc câu đã chọn không còn hiển thị. */
  interface AnswerStats {
    Long getThreadId();

    Long getAnswerCount();

    Instant getLastAnswerAt();

    Long getAcceptedAnswerId();
  }
}
