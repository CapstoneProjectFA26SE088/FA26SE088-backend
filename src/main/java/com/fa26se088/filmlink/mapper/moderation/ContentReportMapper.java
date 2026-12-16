package com.fa26se088.filmlink.mapper.moderation;

import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse;
import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse.Outcome;
import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse.Status;
import com.fa26se088.filmlink.dto.moderation.response.ReporterReportResponse;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import org.springframework.stereotype.Component;

@Component
public class ContentReportMapper {

  /** UC49: người gửi chỉ thấy kết quả ở mức chung. */
  public MyContentReportResponse toMyResponse(ContentReport report) {
    return new MyContentReportResponse(
        report.getId(),
        report.getTargetType(),
        report.getTargetId(),
        report.getViolationType(),
        report.getDescription(),
        report.getStatus() == ContentReportStatus.OPEN ? Status.OPEN : Status.HANDLED,
        switch (report.getStatus()) {
          case OPEN -> null;
          case ACTIONED -> Outcome.CONTENT_ACTIONED;
          case DISMISSED -> Outcome.NO_VIOLATION;
        },
        report.getCreatedAt(),
        report.getHandledAt());
  }

  /** UH-29: bản cho Moderator, có trạng thái thật. */
  public ReporterReportResponse toReporterResponse(ContentReport report, String excerpt) {
    return new ReporterReportResponse(
        report.getId(),
        report.getTargetType(),
        report.getTargetId(),
        excerpt,
        report.getViolationType(),
        report.getDescription(),
        report.getStatus(),
        report.getModerationActionId(),
        report.getCreatedAt(),
        report.getHandledAt());
  }
}
