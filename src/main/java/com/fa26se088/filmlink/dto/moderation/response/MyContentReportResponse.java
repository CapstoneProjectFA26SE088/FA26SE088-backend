package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import java.time.Instant;

/**
 * UC49: báo cáo nhìn từ phía người gửi. Không lộ DISMISSED / ACTIONED, hình phạt hay Moderator.
 *
 * @param outcome null khi còn OPEN
 */
public record MyContentReportResponse(
    Long id,
    ModeratableContentType targetType,
    Long targetId,
    ViolationType violationType,
    String description,
    Status status,
    Outcome outcome,
    Instant createdAt,
    Instant handledAt) {

  public enum Status {
    OPEN,
    HANDLED
  }

  public enum Outcome {
    /** Nội dung đã bị ẩn hoặc gỡ. */
    CONTENT_ACTIONED,
    /** Nội dung được giữ, hoặc báo cáo bị bác. */
    NO_VIOLATION
  }
}
