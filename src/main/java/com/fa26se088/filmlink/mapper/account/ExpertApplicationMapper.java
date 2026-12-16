package com.fa26se088.filmlink.mapper.account;

import com.fa26se088.filmlink.dto.account.response.ExpertApplicantResponse;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicationResponse;
import com.fa26se088.filmlink.entity.account.ExpertUpgradeApplication;
import org.springframework.stereotype.Component;

/** Chuyển hồ sơ nâng cấp Expert sang DTO. */
@Component
public class ExpertApplicationMapper {

  /** {@code applicant} null khi trả cho chính người nộp. */
  public ExpertApplicationResponse toResponse(
      ExpertUpgradeApplication application, ExpertApplicantResponse applicant) {
    return new ExpertApplicationResponse(
        application.getId(),
        application.getStatus(),
        application.getPortfolioUrl().lines().toList(),
        application.getExperienceSummary(),
        application.getRejectionReason(),
        application.getReviewedAt(),
        application.getCreatedAt(),
        applicant);
  }
}
