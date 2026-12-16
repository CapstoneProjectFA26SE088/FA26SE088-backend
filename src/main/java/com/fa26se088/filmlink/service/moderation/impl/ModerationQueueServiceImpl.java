package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.dto.account.response.AccountBriefResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationAccountResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationQueueItemResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse.Author;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse.Content;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse.OpenReport;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse.Reporter;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse.SanctionCount;
import com.fa26se088.filmlink.dto.moderation.response.ReporterReportResponse;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import com.fa26se088.filmlink.mapper.moderation.ContentReportMapper;
import com.fa26se088.filmlink.repository.moderation.AccountSuspensionRepository;
import com.fa26se088.filmlink.repository.moderation.ContentReportRepository;
import com.fa26se088.filmlink.repository.moderation.ModerationActionRepository;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.community.ModeratableContentService.ContentSnapshot;
import com.fa26se088.filmlink.service.moderation.ModerationQueueService;
import com.fa26se088.filmlink.service.moderation.impl.ModeratableContentRegistry.ContentKey;
import com.fa26se088.filmlink.service.moderation.impl.ReporterWeightReader.QueueRow;
import com.fa26se088.filmlink.service.moderation.impl.ReporterWeightReader.ReporterWeight;
import com.fa26se088.filmlink.utils.TextUtils;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CR-02: thứ tự do câu truy vấn quyết định, bỏ qua {@code sort} của client. */
@Service
@RequiredArgsConstructor
public class ModerationQueueServiceImpl implements ModerationQueueService {

  private static final int EXCERPT_LENGTH = 200;

  private final ModeratableContentRegistry contentRegistry;
  private final ReporterWeightReader weightReader;
  private final ContentReportRepository reportRepository;
  private final ModerationActionRepository actionRepository;
  private final AccountSuspensionRepository suspensionRepository;
  private final AuthorSanctionPolicy sanctionPolicy;
  private final ModerationActionResponseAssembler actionAssembler;
  private final ContentReportMapper reportMapper;
  private final UserAccountService userAccountService;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ModerationQueueItemResponse> getQueue(
      ModeratableContentType targetType,
      ViolationType violationType,
      Integer minReports,
      Pageable pageable) {
    if (targetType != null) {
      contentRegistry.require(targetType);
    }
    if (minReports != null && minReports < 1) {
      throw ModerationErrors.field("minReports", "Số báo cáo tối thiểu từ 1.");
    }
    Page<QueueRow> page =
        weightReader.findQueue(
            targetType,
            violationType,
            minReports == null ? 1 : minReports,
            sanctionPolicy.windowStart(),
            unsorted(pageable));
    List<ContentKey> keys = page.getContent().stream().map(QueueRow::key).toList();
    Map<ContentKey, ContentSnapshot> contents = contentRegistry.findAll(keys);
    Map<ContentKey, Map<ViolationType, Long>> violations = weightReader.countViolations(keys);
    return PageResponse.from(
        page,
        row -> {
          ContentSnapshot content = contents.get(row.key());
          return new ModerationQueueItemResponse(
              content.targetType(),
              content.targetId(),
              content.status(),
              excerptOf(content),
              new ModerationAccountResponse(content.authorAccountId(), content.authorName()),
              row.openReportCount(),
              row.weightedScore(),
              violations.getOrDefault(row.key(), Map.of()),
              row.firstReportedAt(),
              row.lastReportedAt());
        });
  }

  @Override
  @Transactional(readOnly = true)
  public ModerationTargetDetailResponse getTarget(
      ModeratableContentType targetType, Long targetId) {
    ContentSnapshot content = contentRegistry.get(targetType, targetId);
    return new ModerationTargetDetailResponse(
        content.targetType(),
        content.targetId(),
        content.status(),
        content.revision(),
        new Content(
            content.text(), content.imageUrls(), content.createdAt(), content.updatedAt()),
        content.context(),
        toAuthor(content),
        toOpenReports(
            reportRepository.findByTarget(targetType, targetId, ContentReportStatus.OPEN)),
        actionAssembler.toHistory(actionRepository.findHistory(targetType, targetId)));
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<ReporterReportResponse> getReporterReports(
      Long reporterAccountId, ContentReportStatus status, Pageable pageable) {
    Page<ContentReport> page =
        reportRepository.findByReporter(reporterAccountId, status, unsorted(pageable));
    Map<ContentKey, ContentSnapshot> contents =
        contentRegistry.findAll(
            page.getContent().stream().map(ModerationQueueServiceImpl::keyOf).toList());
    return PageResponse.from(
        page,
        report -> reportMapper.toReporterResponse(report, excerptOf(contents.get(keyOf(report)))));
  }

  private Author toAuthor(ContentSnapshot content) {
    List<AuthorSanction> sanctions =
        sanctionPolicy.findSanctionsInForce(content.authorAccountId());
    long locks = sanctions.stream().filter(AuthorSanction::isLock).count();
    return new Author(
        content.authorAccountId(),
        content.authorName(),
        content.authorRole(),
        suspensionRepository
            .findActiveUntil(content.authorAccountId(), clock.instant())
            .orElse(null),
        new SanctionCount(sanctions.size() - locks, locks),
        AuthorSanctionPolicy.escalate(AuthorSanction.WARNING, content.authorRole(), sanctions));
  }

  private List<OpenReport> toOpenReports(List<ContentReport> reports) {
    Set<Long> reporterIds =
        reports.stream().map(ContentReport::getReporterAccountId).collect(Collectors.toSet());
    Map<Long, ReporterWeight> weights =
        weightReader.findWeights(reporterIds, sanctionPolicy.windowStart());
    Map<Long, AccountBriefResponse> accounts = userAccountService.getAccountBriefs(reporterIds);
    return reports.stream()
        .map(
            report -> {
              Long reporterId = report.getReporterAccountId();
              ReporterWeight weight = weights.get(reporterId);
              return new OpenReport(
                  report.getId(),
                  new Reporter(
                      reporterId,
                      accounts.get(reporterId).fullName(),
                      weight.dismissed(),
                      weight.weight()),
                  report.getViolationType(),
                  report.getDescription(),
                  report.getCreatedAt());
            })
        .toList();
  }

  private static ContentKey keyOf(ContentReport report) {
    return new ContentKey(report.getTargetType(), report.getTargetId());
  }

  private static String excerptOf(ContentSnapshot content) {
    return content.text() == null ? null : TextUtils.excerpt(content.text(), EXCERPT_LENGTH);
  }

  private static Pageable unsorted(Pageable pageable) {
    return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
  }
}
