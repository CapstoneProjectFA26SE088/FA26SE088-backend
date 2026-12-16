package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * UC50: một dòng hàng đợi, gom mọi báo cáo OPEN của một nội dung.
 *
 * @param excerpt tối đa 200 ký tự; null khi bài feed không có caption
 * @param weightedScore tổng trọng số người báo cáo (UH-29)
 */
public record ModerationQueueItemResponse(
    ModeratableContentType targetType,
    Long targetId,
    ContentStatus contentStatus,
    String excerpt,
    ModerationAccountResponse author,
    long openReportCount,
    BigDecimal weightedScore,
    Map<ViolationType, Long> violationTypes,
    Instant firstReportedAt,
    Instant lastReportedAt) {}
