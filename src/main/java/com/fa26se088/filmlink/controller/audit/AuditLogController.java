package com.fa26se088.filmlink.controller.audit;

import com.fa26se088.filmlink.dto.audit.request.AuditLogFilter;
import com.fa26se088.filmlink.dto.audit.response.AuditLogResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditOutcome;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin xem audit log (BR-32, CR-16). */
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@RequiredArgsConstructor
@Tag(name = "Audit Log", description = "Admin xem lịch sử thao tác nhạy cảm")
public class AuditLogController {

  private final AuditLogService auditLogService;

  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(
      summary =
          "Danh sách audit log, mới nhất trước; lọc theo targetType/targetTypes, targetId, action,"
              + " actorAccountId, outcome và khoảng thời gian from..to")
  public PageResponse<AuditLogResponse> search(
      @RequestParam(required = false) AuditTargetType targetType,
      @RequestParam(required = false) List<AuditTargetType> targetTypes,
      @RequestParam(required = false) Long targetId,
      @RequestParam(required = false) AuditAction action,
      @RequestParam(required = false) Long actorAccountId,
      @RequestParam(required = false) AuditOutcome outcome,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @PageableDefault(size = 20) Pageable pageable) {
    AuditLogFilter filter =
        new AuditLogFilter(
            targetType, targetTypes, targetId, action, actorAccountId, outcome, from, to);
    return auditLogService.search(filter, pageable);
  }
}
