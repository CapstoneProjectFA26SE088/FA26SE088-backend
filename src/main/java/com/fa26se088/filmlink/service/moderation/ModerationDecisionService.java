package com.fa26se088.filmlink.service.moderation;

import com.fa26se088.filmlink.dto.moderation.request.BulkDismissReportsRequest;
import com.fa26se088.filmlink.dto.moderation.request.ModerationDecisionRequest;
import com.fa26se088.filmlink.dto.moderation.request.RestoreModerationActionRequest;
import com.fa26se088.filmlink.dto.moderation.response.BulkDismissReportsResponse;
import com.fa26se088.filmlink.dto.moderation.response.ModerationActionResponse;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;

/** UC50: quyết định, hoàn tác (UH-31) và bác hàng loạt (UH-29). */
public interface ModerationDecisionService {

  ModerationActionResponse decide(
      Long moderatorId,
      ModeratableContentType targetType,
      Long targetId,
      ModerationDecisionRequest request);

  ModerationActionResponse restore(
      Long moderatorId, Long actionId, RestoreModerationActionRequest request);

  BulkDismissReportsResponse bulkDismiss(Long moderatorId, BulkDismissReportsRequest request);
}
