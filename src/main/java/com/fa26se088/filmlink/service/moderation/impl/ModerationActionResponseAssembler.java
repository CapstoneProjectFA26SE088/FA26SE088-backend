package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.dto.account.response.AccountBriefResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationAccountResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationActionResponse;
import com.fa26se088.filmlink.entity.moderation.AccountSuspension;
import com.fa26se088.filmlink.entity.moderation.ModerationAction;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.repository.moderation.AccountSuspensionRepository;
import com.fa26se088.filmlink.repository.moderation.ContentReportRepository;
import com.fa26se088.filmlink.repository.moderation.ContentReportRepository.ActionReportCount;
import com.fa26se088.filmlink.service.account.UserAccountService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Ghép quyết định với Moderator, khoá tạm và số báo cáo đã xử lý. */
@Component
@RequiredArgsConstructor
class ModerationActionResponseAssembler {

  private final ContentReportRepository reportRepository;
  private final AccountSuspensionRepository suspensionRepository;
  private final UserAccountService userAccountService;

  /** Response của quyết định vừa tạo, khi còn biết hình phạt Moderator chọn. */
  ModerationActionResponse toResponse(
      ModerationAction action,
      AuthorSanction requestedSanction,
      Instant suspensionEndsAt,
      long resolvedReportCount) {
    return toResponse(
        action,
        requestedSanction,
        requestedSanction != action.getAuthorSanction(),
        suspensionEndsAt,
        resolvedReportCount,
        moderatorsOf(List.of(action)));
  }

  /**
   * Lịch sử đọc từ DB, chỉ có mức thực áp. NONE và WARNING chắc chắn đúng mức Moderator chọn;
   * LOCK_* có thể do tự nâng mức nên không suy ra được, trả null.
   */
  List<ModerationActionResponse> toHistory(List<ModerationAction> actions) {
    if (actions.isEmpty()) {
      return List.of();
    }
    List<Long> ids = actions.stream().map(ModerationAction::getId).toList();
    Map<Long, Instant> suspensionEnds =
        suspensionRepository.findByModerationActionIdIn(ids).stream()
            .collect(
                Collectors.toMap(
                    AccountSuspension::getModerationActionId, AccountSuspension::getEndsAt));
    Map<Long, Long> reportCounts =
        reportRepository.countByActions(ids).stream()
            .collect(
                Collectors.toMap(ActionReportCount::getActionId, ActionReportCount::getTotal));
    Map<Long, AccountBriefResponse> moderators = moderatorsOf(actions);
    return actions.stream()
        .map(
            action -> {
              boolean lock = action.getAuthorSanction().isLock();
              return toResponse(
                  action,
                  lock ? null : action.getAuthorSanction(),
                  lock ? null : Boolean.FALSE,
                  suspensionEnds.get(action.getId()),
                  reportCounts.getOrDefault(action.getId(), 0L),
                  moderators);
            })
        .toList();
  }

  private Map<Long, AccountBriefResponse> moderatorsOf(List<ModerationAction> actions) {
    return userAccountService.getAccountBriefs(
        actions.stream().map(ModerationAction::getModeratorAccountId).collect(Collectors.toSet()));
  }

  private static ModerationActionResponse toResponse(
      ModerationAction action,
      AuthorSanction requestedSanction,
      Boolean escalated,
      Instant suspensionEndsAt,
      long resolvedReportCount,
      Map<Long, AccountBriefResponse> moderators) {
    AccountBriefResponse moderator = moderators.get(action.getModeratorAccountId());
    return new ModerationActionResponse(
        action.getId(),
        action.getTargetType(),
        action.getTargetId(),
        action.getDecision(),
        action.getReason(),
        requestedSanction,
        action.getAuthorSanction(),
        escalated,
        suspensionEndsAt,
        resolvedReportCount,
        action.getRevertsActionId(),
        new ModerationAccountResponse(moderator.id(), moderator.fullName()),
        action.getCreatedAt());
  }
}
