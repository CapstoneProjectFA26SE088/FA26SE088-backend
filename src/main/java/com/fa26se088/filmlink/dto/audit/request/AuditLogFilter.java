package com.fa26se088.filmlink.dto.audit.request;

import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditOutcome;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import java.time.Instant;
import java.util.List;

/** Bộ lọc tra cứu audit log dành cho Admin (BR-32). */
public record AuditLogFilter(
    AuditTargetType targetType,
    List<AuditTargetType> targetTypes,
    Long targetId,
    AuditAction action,
    Long actorAccountId,
    AuditOutcome outcome,
    Instant from,
    Instant to) {}
