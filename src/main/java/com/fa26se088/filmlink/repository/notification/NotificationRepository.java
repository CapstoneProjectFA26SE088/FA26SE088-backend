package com.fa26se088.filmlink.repository.notification;

import com.fa26se088.filmlink.entity.notification.Notification;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

  Page<Notification> findByUserAccountId(Long userAccountId, Pageable pageable);

  Page<Notification> findByUserAccountIdAndReadFalse(Long userAccountId, Pageable pageable);

  Optional<Notification> findByIdAndUserAccountId(Long id, Long userAccountId);

  long countByUserAccountIdAndReadFalse(Long userAccountId);

  /** Đổi nội dung thông báo chưa đọc của một nhóm gộp; trả 0 khi không còn dòng nào chưa đọc. */
  @Modifying
  @Query(
      "update Notification n set n.content = :content, n.updatedAt = :now"
          + " where n.userAccountId = :accountId and n.targetType = :targetType"
          + " and n.targetId = :targetId and n.read = false")
  int updateUnreadContent(
      @Param("accountId") Long accountId,
      @Param("targetType") String targetType,
      @Param("targetId") Long targetId,
      @Param("content") String content,
      @Param("now") Instant now);

  @Modifying
  @Query(
      "update Notification n set n.read = true, n.readAt = :now, n.updatedAt = :now"
          + " where n.userAccountId = :accountId and n.read = false")
  int markAllRead(@Param("accountId") Long accountId, @Param("now") Instant now);
}
