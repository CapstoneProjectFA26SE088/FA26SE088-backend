package com.fa26se088.filmlink.dto.account.response;

import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Hồ sơ nâng cấp Expert (UC09, UC10). {@code applicant} chỉ có ở API Admin. */
public record ExpertApplicationResponse(
    Long id,
    ExpertApplicationStatus status,
    List<String> portfolioUrls,
    String experienceSummary,
    String rejectionReason,
    Instant reviewedAt,
    Instant createdAt,
    @JsonInclude(JsonInclude.Include.NON_NULL) ExpertApplicantResponse applicant) {}
