package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.ForumThread;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ForumThreadRepository extends JpaRepository<ForumThread, Long> {

  Optional<ForumThread> findByIdAndStatus(Long id, ContentStatus status);

  /** {@code SELECT ... FOR UPDATE}: tuần tự hoá trả lời, sửa, gỡ, chọn câu hay nhất và khoá. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from ForumThread t where t.id = :id")
  Optional<ForumThread> findByIdForUpdate(@Param("id") Long id);

  /**
   * UC41: danh sách công khai, mới nhất trước; {@code topic} null = không lọc.
   *
   * @param titlePattern mẫu LIKE viết thường, ký tự {@code ! % _} của người dùng đã escape bằng
   *     {@code !}; {@code %} = không lọc
   * @param unansweredOnly chỉ thread chưa có câu trả lời nào đang hiển thị
   */
  @Query(
      """
      select t from ForumThread t
      where t.status = :status
        and (:topic is null or t.topic = :topic)
        and lower(t.title) like :titlePattern escape '!'
        and (:unansweredOnly = false or not exists (
              select 1 from ForumAnswer a
              where a.forumThreadId = t.id and a.status = :status))
      order by t.createdAt desc, t.id desc
      """)
  Page<ForumThread> search(
      @Param("status") ContentStatus status,
      @Param("topic") ForumTopic topic,
      @Param("titlePattern") String titlePattern,
      @Param("unansweredOnly") boolean unansweredOnly,
      Pageable pageable);

  /** Thread của một tác giả trừ trạng thái {@code excluded}, mới nhất trước. */
  @Query(
      "select t from ForumThread t where t.authorAccountId = :accountId and t.status <> :excluded"
          + " order by t.createdAt desc, t.id desc")
  Page<ForumThread> findByAuthor(
      @Param("accountId") Long accountId,
      @Param("excluded") ContentStatus excluded,
      Pageable pageable);

  /** Đặt câu trả lời hay nhất; null = bỏ chọn. Không đổi {@code updated_at}. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("update ForumThread t set t.acceptedAnswerId = :answerId where t.id = :id")
  void updateAcceptedAnswer(@Param("id") Long id, @Param("answerId") Long answerId);

  /** Khoá, hoặc mở khoá khi cả hai giá trị null. Không đổi {@code updated_at}. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update ForumThread t set t.lockedAt = :lockedAt, t.lockedByAccountId = :lockedBy"
          + " where t.id = :id")
  void updateLock(
      @Param("id") Long id, @Param("lockedAt") Instant lockedAt, @Param("lockedBy") Long lockedBy);
}
