package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;

/**
 * UC50, SCR-50: mọi thông tin để Moderator quyết định, kể cả khi nội dung đã HIDDEN / REMOVED.
 *
 * @param contentRevision chuỗi opaque, gửi lại nguyên văn khi quyết định
 * @param openReports cũ nhất trước
 * @param history cũ nhất trước
 */
public record ModerationTargetDetailResponse(
    ModeratableContentType targetType,
    Long targetId,
    ContentStatus contentStatus,
    String contentRevision,
    Content content,
    ModerationContextResponse context,
    Author author,
    List<OpenReport> openReports,
    List<ModerationActionResponse> history) {

  public record Content(String text, List<URI> imageUrls, Instant createdAt, Instant updatedAt) {}

  /**
   * @param activeSuspensionUntil null khi không bị khoá tạm
   * @param suggestedSanction mức sẽ được áp nếu Moderator chọn WARNING
   */
  public record Author(
      Long accountId,
      String displayName,
      UserAccountRole role,
      Instant activeSuspensionUntil,
      SanctionCount sanctionsLast90Days,
      AuthorSanction suggestedSanction) {}

  /** Không tính hình phạt đã hoàn tác. */
  public record SanctionCount(long warnings, long locks) {}

  public record OpenReport(
      Long id,
      Reporter reporter,
      ViolationType violationType,
      String description,
      Instant createdAt) {}

  public record Reporter(
      Long accountId, String displayName, long dismissedLast90Days, BigDecimal weight) {}
}
