package com.fa26se088.filmlink.service.account;

import com.fa26se088.filmlink.dto.account.request.RejectExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.request.SubmitExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicationResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.enums.ExpertApplicationStatus;
import org.springframework.data.domain.Pageable;

/** Hồ sơ nâng cấp Photography Expert: Photographer nộp (UC09), Admin xét (UC10). */
public interface ExpertApplicationService {

  /**
   * UC09: nộp hồ sơ. Đã là Expert → 409 {@code EXPERT_ALREADY_GRANTED}; đang có hồ sơ chờ → 409
   * {@code EXPERT_APPLICATION_PENDING_EXISTS}.
   */
  ExpertApplicationResponse submit(Long accountId, SubmitExpertApplicationRequest request);

  /** UC09: hồ sơ gần nhất của mình; chưa nộp → 404. */
  ExpertApplicationResponse getLatest(Long accountId);

  /** UC10: hồ sơ theo trạng thái, cũ nhất trước. */
  PageResponse<ExpertApplicationResponse> getApplications(
      ExpertApplicationStatus status, Pageable pageable);

  /** UC10: chi tiết một hồ sơ kèm người nộp. */
  ExpertApplicationResponse getApplication(Long applicationId);

  /** UC10, BR-02: duyệt hồ sơ, người nộp thành {@code PHOTOGRAPHY_EXPERT} trên cùng tài khoản. */
  ExpertApplicationResponse approve(Long adminAccountId, Long applicationId);

  /** UC10: từ chối hồ sơ kèm lý do; người nộp được nộp hồ sơ mới. */
  ExpertApplicationResponse reject(
      Long adminAccountId, Long applicationId, RejectExpertApplicationRequest request);
}
