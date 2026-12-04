package com.fa26se088.filmlink.mapper.notification;

import com.fa26se088.filmlink.dto.notification.response.NotificationResponse;
import com.fa26se088.filmlink.entity.notification.Notification;
import org.springframework.stereotype.Component;

@Component
public class NotificationMapper {

  public NotificationResponse toResponse(Notification notification) {
    return new NotificationResponse(
        notification.getId(),
        notification.getNotificationType(),
        notification.getTitle(),
        notification.getContent(),
        notification.getLinkPath(),
        notification.getTargetType(),
        notification.getTargetId(),
        notification.isRead(),
        notification.getReadAt(),
        notification.getCreatedAt());
  }
}
