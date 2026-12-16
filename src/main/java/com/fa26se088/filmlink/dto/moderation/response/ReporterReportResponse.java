package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import java.time.Instant;

/**
 * UH-29: báo cáo của một người gửi, để Moderator xem trước khi bác hàng loạt.
 *
 * @param excerpt trích nội dung bị báo cáo, tối đa 200 ký tự
 * @param moderationActionId null khi còn OPEN hoặc bị bác hàng loạt
 */
public record ReporterReportResponse(
    Long id,
    ModeratableContentType targetType,
    Long targetId,
    String excerpt,
    ViolationType violationType,
    String description,
    ContentReportStatus status,
    Long moderationActionId,
    Instant createdAt,
    Instant handledAt) {}
