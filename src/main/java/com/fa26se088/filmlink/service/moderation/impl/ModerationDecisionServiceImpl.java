package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.moderation.request.BulkDismissReportsRequest;
import com.fa26se088.filmlink.dto.moderation.request.ModerationDecisionRequest;
import com.fa26se088.filmlink.dto.moderation.request.RestoreModerationActionRequest;
import com.fa26se088.filmlink.dto.moderation.response.BulkDismissReportsResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationActionResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.AccountSuspension;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.ModerationAction;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ModerationDecision;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.moderation.AccountSuspensionRepository;
import com.fa26se088.filmlink.repository.moderation.ContentReportRepository;
import com.fa26se088.filmlink.repository.moderation.ModerationActionRepository;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.community.ModeratableContentService.ContentSnapshot;
import com.fa26se088.filmlink.service.moderation.ModerationDecisionService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ModerationDecisionServiceImpl implements ModerationDecisionService {

  private static final Duration MAX_BULK_DISMISS_PERIOD = Duration.ofDays(7);

  private final ModeratableContentRegistry contentRegistry;
  private final ModerationLocks locks;
  private final ContentReportRepository reportRepository;
  private final ModerationActionRepository actionRepository;
  private final AccountSuspensionRepository suspensionRepository;
  private final AuthorSanctionPolicy sanctionPolicy;
  private final ModerationActionResponseAssembler actionAssembler;
  private final ModerationNotifier notifier;
  private final AuthenticationService authenticationService;
  private final AuditLogService auditLogService;
  private final Clock clock;

  /**
   * UC50, BR-15, BR-32, UH-30. Dòng nội dung bị khoá tới hết transaction, nên hai Moderator cùng
   * quyết định thì người sau thấy báo cáo đã đóng hoặc {@code contentRevision} đã đổi.
   */
  @Override
  @Transactional
  public ModerationActionResponse decide(
      Long moderatorId,
      ModeratableContentType targetType,
      Long targetId,
      ModerationDecisionRequest request) {
    ModerationDecision decision = request.decision();
    AuthorSanction requested =
        request.authorSanction() == null ? AuthorSanction.NONE : request.authorSanction();
    contentRegistry.require(targetType);
    String reason = requireValid(decision, requested, request.reason());

    ContentSnapshot content = contentRegistry.lock(targetType, targetId);
    List<ContentReport> reports =
        reportRepository.findByTargetForUpdate(targetType, targetId, ContentReportStatus.OPEN);
    requireDecidable(content, reports, decision, request.contentRevision());
    AuthorSanction applied = applicableSanction(requested, content);

    Instant now = clock.instant();
    ModerationAction action =
        actionRepository.save(
            ModerationAction.builder()
                .targetType(targetType)
                .targetId(targetId)
                .decision(decision)
                .reason(reason)
                .contentAuthorAccountId(content.authorAccountId())
                .authorSanction(applied)
                .moderatorAccountId(moderatorId)
                .createdAt(now)
                .build());
    ContentStatus newStatus = statusAfter(decision, content.status());
    if (newStatus != content.status()) {
      contentRegistry.require(targetType).changeStatus(targetId, content.status(), newStatus);
    }
    ContentReportStatus result =
        decision == ModerationDecision.KEEP
            ? ContentReportStatus.DISMISSED
            : ContentReportStatus.ACTIONED;
    reports.forEach(report -> report.handle(result, action.getId(), moderatorId, now));
    Instant suspensionEndsAt = suspendAuthor(action);

    Map<String, Object> after = new HashMap<>();
    after.put("status", newStatus.name());
    after.put("moderationActionId", action.getId());
    after.put("resolvedReportCount", reports.size());
    after.put("requestedSanction", requested.name());
    after.put("appliedSanction", applied.name());
    after.put("escalated", requested != applied);
    if (suspensionEndsAt != null) {
      after.put("suspensionEndsAt", suspensionEndsAt.toString());
    }
    auditLogService.recordSuccess(
        new AuditEntry(
            auditActionOf(decision),
            AuditTargetType.valueOf(targetType.name()),
            targetId,
            reason,
            Map.of("status", content.status().name()),
            after));
    notifier.notifyDecision(action, suspensionEndsAt, reports);
    return actionAssembler.toResponse(action, requested, suspensionEndsAt, reports.size());
  }

  /**
   * UH-31: hoàn tác là một action RESTORE mới, trả nội dung về trạng thái trước action gốc. Báo cáo
   * của action gốc giữ nguyên; hình phạt gốc không còn tính vào nâng mức.
   */
  @Override
  @Transactional
  public ModerationActionResponse restore(
      Long moderatorId, Long actionId, RestoreModerationActionRequest request) {
    String reason = ModerationErrors.requireReason(request.reason());
    ModerationAction original =
        actionRepository
            .findById(actionId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy quyết định kiểm duyệt."));
    ModeratableContentType targetType = original.getTargetType();
    Long targetId = original.getTargetId();
    ContentSnapshot content = contentRegistry.lock(targetType, targetId);
    ContentStatus restoredStatus = requireRestorable(original, content);
    locks.lockAuthor(original.getContentAuthorAccountId());

    Instant now = clock.instant();
    ModerationAction action =
        actionRepository.save(
            ModerationAction.builder()
                .targetType(targetType)
                .targetId(targetId)
                .decision(ModerationDecision.RESTORE)
                .reason(reason)
                .contentAuthorAccountId(original.getContentAuthorAccountId())
                .authorSanction(AuthorSanction.NONE)
                .revertsActionId(actionId)
                .moderatorAccountId(moderatorId)
                .createdAt(now)
                .build());
    contentRegistry.require(targetType).changeStatus(targetId, content.status(), restoredStatus);
    Optional<AccountSuspension> active =
        suspensionRepository
            .findByModerationActionId(actionId)
            .filter(found -> found.getLiftedAt() == null && found.getEndsAt().isAfter(now));
    active.ifPresent(suspension -> suspension.lift(moderatorId, now));

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.MODERATION_CONTENT_RESTORED,
            AuditTargetType.valueOf(targetType.name()),
            targetId,
            reason,
            Map.of("status", content.status().name()),
            Map.of(
                "status", restoredStatus.name(),
                "moderationActionId", action.getId(),
                "revertsActionId", actionId,
                "suspensionLifted", active.isPresent())));
    notifier.notifyRestored(action, restoredStatus, active.isPresent());
    return actionAssembler.toResponse(action, AuthorSanction.NONE, null, 0);
  }

  /** UH-29: báo cáo bị bác làm giảm trọng số người gửi; không báo cho người gửi. */
  @Override
  @Transactional
  public BulkDismissReportsResponse bulkDismiss(
      Long moderatorId, BulkDismissReportsRequest request) {
    String reason = ModerationErrors.requireReason(request.reason());
    if (request.to().isBefore(request.from())) {
      throw ModerationErrors.field("to", "Thời điểm kết thúc phải sau thời điểm bắt đầu.");
    }
    if (Duration.between(request.from(), request.to()).compareTo(MAX_BULK_DISMISS_PERIOD) > 0) {
      throw ModerationErrors.field("to", "Khoảng thời gian tối đa 7 ngày.");
    }
    List<ContentReport> reports =
        reportRepository.findByReporterForUpdate(
            request.reporterAccountId(), ContentReportStatus.OPEN, request.from(), request.to());
    if (!reports.isEmpty()) {
      Instant now = clock.instant();
      reports.forEach(
          report -> report.handle(ContentReportStatus.DISMISSED, null, moderatorId, now));
      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.MODERATION_REPORTS_BULK_DISMISSED,
              AuditTargetType.USER_ACCOUNT,
              request.reporterAccountId(),
              reason,
              null,
              Map.of(
                  "from", request.from().toString(),
                  "to", request.to().toString(),
                  "dismissedCount", reports.size())));
    }
    return new BulkDismissReportsResponse(reports.size());
  }

  // ---------------------------------------------------------------- điều kiện

  /** Kiểm request, trả lý do đã chuẩn hoá (null khi KEEP không có lý do). */
  private static String requireValid(
      ModerationDecision decision, AuthorSanction sanction, String reason) {
    if (decision == ModerationDecision.RESTORE) {
      throw ModerationErrors.field("decision", "Quyết định là KEEP, HIDE hoặc REMOVE.");
    }
    if (decision != ModerationDecision.KEEP) {
      return ModerationErrors.requireReason(reason);
    }
    if (sanction != AuthorSanction.NONE) {
      throw new BusinessException(
          ErrorCode.MODERATION_SANCTION_NOT_ALLOWED,
          "Không áp hình phạt khi giữ nguyên nội dung.");
    }
    return reason == null || reason.isBlank() ? null : reason.strip();
  }

  /** Được REMOVE nội dung đang HIDDEN mà không cần báo cáo mới (nâng mức xử lý). */
  private static void requireDecidable(
      ContentSnapshot content,
      List<ContentReport> openReports,
      ModerationDecision decision,
      String contentRevision) {
    boolean removingHidden =
        decision == ModerationDecision.REMOVE && content.status() == ContentStatus.HIDDEN;
    if (openReports.isEmpty() && !removingHidden) {
      throw new BusinessException(
          ErrorCode.MODERATION_NO_OPEN_REPORT,
          "Nội dung không còn báo cáo chờ xử lý, có thể Moderator khác đã xử lý.");
    }
    if (!content.revision().equals(contentRevision)) {
      throw new BusinessException(
          ErrorCode.MODERATION_CONTENT_CHANGED,
          "Nội dung đã thay đổi sau khi bạn mở. Vui lòng tải lại và xem bản mới.");
    }
    boolean allowed =
        switch (decision) {
          case HIDE -> content.status() == ContentStatus.VISIBLE;
          case REMOVE -> content.status() != ContentStatus.REMOVED;
          default -> true;
        };
    if (!allowed) {
      throw new BusinessException(
          ErrorCode.MODERATION_DECISION_INVALID,
          "Quyết định không hợp với trạng thái hiện tại của nội dung.");
    }
  }

  /**
   * UH-31: action gốc phải là HIDE / REMOVE còn hiệu lực (chưa hoàn tác) mới nhất, và nội dung
   * vẫn ở trạng thái action đó đặt.
   *
   * @return trạng thái sau hoàn tác: HIDDEN khi liền trước còn một HIDE hiệu lực, ngược lại VISIBLE
   */
  private ContentStatus requireRestorable(ModerationAction original, ContentSnapshot content) {
    List<ModerationAction> history =
        actionRepository.findHistory(original.getTargetType(), original.getTargetId());
    Set<Long> revertedIds =
        history.stream()
            .map(ModerationAction::getRevertsActionId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    List<ModerationAction> inForce =
        history.stream()
            .filter(ModerationDecisionServiceImpl::hidesContent)
            .filter(action -> !revertedIds.contains(action.getId()))
            .toList();
    if (inForce.isEmpty()
        || !inForce.getLast().getId().equals(original.getId())
        || content.status() != statusAfter(original.getDecision(), content.status())) {
      throw new BusinessException(
          ErrorCode.MODERATION_RESTORE_INVALID,
          "Không hoàn tác được: quyết định đã hoàn tác, đã có quyết định mới hơn, hoặc trạng thái"
              + " nội dung đã đổi.");
    }
    boolean hiddenBefore =
        inForce.size() > 1
            && inForce.get(inForce.size() - 2).getDecision() == ModerationDecision.HIDE;
    return hiddenBefore ? ContentStatus.HIDDEN : ContentStatus.VISIBLE;
  }

  private static boolean hidesContent(ModerationAction action) {
    return action.getDecision() == ModerationDecision.HIDE
        || action.getDecision() == ModerationDecision.REMOVE;
  }

  private static ContentStatus statusAfter(ModerationDecision decision, ContentStatus current) {
    return switch (decision) {
      case HIDE -> ContentStatus.HIDDEN;
      case REMOVE -> ContentStatus.REMOVED;
      default -> current;
    };
  }

  private static AuditAction auditActionOf(ModerationDecision decision) {
    return switch (decision) {
      case KEEP -> AuditAction.MODERATION_CONTENT_KEPT;
      case HIDE -> AuditAction.MODERATION_CONTENT_HIDDEN;
      case REMOVE -> AuditAction.MODERATION_CONTENT_REMOVED;
      case RESTORE -> AuditAction.MODERATION_CONTENT_RESTORED;
    };
  }

  // ---------------------------------------------------------------- hình phạt

  /** UH-30: mức thực áp sau khi tự nâng. */
  private AuthorSanction applicableSanction(AuthorSanction requested, ContentSnapshot content) {
    if (requested == AuthorSanction.NONE) {
      return requested;
    }
    if (requested.isLock() && !AuthorSanctionPolicy.isLockable(content.authorRole())) {
      throw new BusinessException(
          ErrorCode.MODERATION_SANCTION_NOT_ALLOWED,
          "Moderator không khoá được tài khoản này. Vui lòng chuyển Admin.");
    }
    locks.lockAuthor(content.authorAccountId());
    return AuthorSanctionPolicy.escalate(
        requested,
        content.authorRole(),
        sanctionPolicy.findSanctionsInForce(content.authorAccountId()));
  }

  /**
   * Khoá tạm và thu hồi mọi refresh token; trả hạn khoá, null khi hình phạt không khoá. Access
   * token đang có vẫn dùng được tới khi hết hạn.
   *
   * <p>{@code revokeAllTokens} flush rồi xoá persistence context, nên phải là thao tác ghi cuối
   * cùng trên các entity đã nạp.
   */
  private Instant suspendAuthor(ModerationAction action) {
    if (!action.getAuthorSanction().isLock()) {
      return null;
    }
    Instant endsAt = action.getCreatedAt().plus(action.getAuthorSanction().getLockDuration());
    suspensionRepository.save(new AccountSuspension(action, endsAt));
    authenticationService.revokeAllTokens(action.getContentAuthorAccountId());
    return endsAt;
  }
}
