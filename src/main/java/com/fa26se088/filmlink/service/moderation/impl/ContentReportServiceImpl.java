package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.SubmitContentReportRequest;
import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.moderation.ContentReportMapper;
import com.fa26se088.filmlink.repository.moderation.ContentReportRepository;
import com.fa26se088.filmlink.service.community.ModeratableContentService.ContentSnapshot;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.moderation.ContentReportService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ContentReportServiceImpl implements ContentReportService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final ContentReportRepository reportRepository;
  private final ModeratableContentRegistry contentRegistry;
  private final ModerationLocks locks;
  private final SystemParameterService systemParameterService;
  private final ContentReportMapper reportMapper;
  private final Clock clock;

  /**
   * UC49, BR-04, UH-29. Khoá dòng nội dung để báo cáo không lọt vào giữa lúc Moderator đang quyết
   * định trên chính nội dung đó.
   */
  @Override
  @Transactional
  public MyContentReportResponse submit(Long accountId, SubmitContentReportRequest request) {
    contentRegistry.require(request.targetType());
    String description = blankToNull(request.description());
    if (request.violationType() == ViolationType.OTHER && description == null) {
      throw ModerationErrors.field("description", "Mô tả vi phạm khi chọn loại khác.");
    }
    locks.lockReporter(accountId);
    ContentSnapshot content = contentRegistry.lock(request.targetType(), request.targetId());
    if (content.status() != ContentStatus.VISIBLE) {
      throw ModeratableContentRegistry.notFound();
    }
    if (content.authorAccountId().equals(accountId)) {
      throw new BusinessException(
          ErrorCode.REPORT_OWN_CONTENT, "Bạn không thể báo cáo nội dung của chính mình.");
    }
    if (reportRepository.existsByReporterAccountIdAndTargetTypeAndTargetId(
        accountId, request.targetType(), request.targetId())) {
      throw new BusinessException(
          ErrorCode.REPORT_ALREADY_SUBMITTED, "Bạn đã báo cáo nội dung này.");
    }
    requireDailyQuota(accountId);

    ContentReport report = new ContentReport();
    report.setReporterAccountId(accountId);
    report.setTargetType(request.targetType());
    report.setTargetId(request.targetId());
    report.setViolationType(request.violationType());
    report.setDescription(description);
    return reportMapper.toMyResponse(reportRepository.saveAndFlush(report));
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<MyContentReportResponse> getMyReports(Long accountId, Pageable pageable) {
    return PageResponse.from(
        reportRepository.findByReporter(
            accountId, null, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())),
        reportMapper::toMyResponse);
  }

  /** UH-29: hạn mức theo ngày lịch Việt Nam, cùng cách tính với hạn mức chatbot. */
  private void requireDailyQuota(Long accountId) {
    int limit = systemParameterService.getInteger(SystemParameterKey.CONTENT_REPORT_DAILY_LIMIT);
    Instant startOfDay =
        LocalDate.now(clock.withZone(VIETNAM_ZONE)).atStartOfDay(VIETNAM_ZONE).toInstant();
    long sent =
        reportRepository.countByReporterAccountIdAndCreatedAtGreaterThanEqual(
            accountId, startOfDay);
    if (sent >= limit) {
      throw new BusinessException(
          ErrorCode.REPORT_DAILY_LIMIT_EXCEEDED,
          "Bạn đã dùng hết " + limit + " báo cáo hôm nay. Vui lòng quay lại vào ngày mai.");
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
