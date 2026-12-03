package com.fa26se088.filmlink.entity.notification;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Entity;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Thông báo trong app (UC04): một dòng cho mỗi lần gửi tới một tài khoản. */
@Getter
@Setter
@Entity
@Table(name = "notifications")
public class Notification extends BaseEntity {

  @Column(name = "user_account_id", nullable = false, updatable = false)
  private Long userAccountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "notification_type", nullable = false, length = 30)
  private NotificationType notificationType;

  @Column(name = "title", nullable = false, length = 150)
  private String title;

  @Column(name = "content", nullable = false, length = 500)
  private String content;

  @Column(name = "link_path", length = 500)
  private String linkPath;

  @Column(name = "target_type", length = 30)
  private String targetType;

  @Column(name = "target_id")
  private Long targetId;

  @Column(name = "is_read", nullable = false)
  private boolean read;

  @Column(name = "read_at")
  private Instant readAt;
}
