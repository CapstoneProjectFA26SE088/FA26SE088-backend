package com.fa26se088.filmlink.dto.notification.response;

import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import java.time.Instant;

/** Một thông báo trong app. */
public record NotificationResponse(
    Long id,
    NotificationType type,
    String title,
    String content,
    String linkPath,
    String targetType,
    Long targetId,
    boolean read,
    Instant readAt,
    Instant createdAt) {}
