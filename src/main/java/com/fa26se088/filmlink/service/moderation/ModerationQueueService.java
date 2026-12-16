package com.fa26se088.filmlink.service.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationQueueItemResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationTargetDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ReporterReportResponse;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ContentReportStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import org.springframework.data.domain.Pageable;

/** UC50: các màn chỉ đọc của Moderator. */
public interface ModerationQueueService {

  /** SCR-49: nội dung còn báo cáo OPEN, điểm trọng số cao trước; bộ lọc null = không lọc. */
  PageResponse<ModerationQueueItemResponse> getQueue(
      ModeratableContentType targetType,
      ViolationType violationType,
      Integer minReports,
      Pageable pageable);

  /** SCR-50: chi tiết một nội dung, mọi trạng thái. */
  ModerationTargetDetailResponse getTarget(ModeratableContentType targetType, Long targetId);

  /** UH-29: báo cáo của một người gửi, mới nhất trước; {@code status} null = mọi trạng thái. */
  PageResponse<ReporterReportResponse> getReporterReports(
      Long reporterAccountId, ContentReportStatus status, Pageable pageable);
}
