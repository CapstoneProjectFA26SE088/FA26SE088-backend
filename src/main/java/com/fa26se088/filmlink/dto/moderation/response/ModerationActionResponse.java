package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ModerationDecision;
import java.time.Instant;

/**
 * UC50: một quyết định kiểm duyệt.
 *
 * @param requestedSanction hình phạt Moderator chọn; null trong lịch sử khi {@code appliedSanction}
 *     là LOCK_*, vì DB chỉ lưu mức thực áp
 * @param escalated BE đã tự nâng mức (UH-30); null cùng điều kiện với {@code requestedSanction}
 * @param suspensionEndsAt hạn khoá tạm ban đầu, không đổi khi khoá được gỡ sớm
 * @param revertsActionId action gốc, chỉ có khi {@code decision = RESTORE}
 */
public record ModerationActionResponse(
    Long id,
    ModeratableContentType targetType,
    Long targetId,
    ModerationDecision decision,
    String reason,
    AuthorSanction requestedSanction,
    AuthorSanction appliedSanction,
    Boolean escalated,
    Instant suspensionEndsAt,
    long resolvedReportCount,
    Long revertsActionId,
    ModerationAccountResponse moderator,
    Instant createdAt) {}
