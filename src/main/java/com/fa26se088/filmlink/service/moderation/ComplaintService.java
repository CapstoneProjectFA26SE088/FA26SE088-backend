package com.fa26se088.filmlink.service.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.RequestComplaintInformationRequest;
import com.fa26se088.filmlink.dto.moderation.request.ResolveComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintRequest;
import com.fa26se088.filmlink.dto.moderation.request.SubmitComplaintStatementRequest;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintDetailResponse;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSubmissionResult;
import com.fa26se088.filmlink.dto.moderation.response.ComplaintSummaryResponse;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** UC51 / UC52: nghiệp vụ khiếu nại liên quan đến tiền và đơn hàng. */
public interface ComplaintService {

  /** UC51: mở khiếu nại mới (201) hoặc gộp vào khiếu nại cùng loại đang mở của đơn (200). */
  ComplaintSubmissionResult submitOrderComplaint(
      Long actorAccountId, SubmitComplaintRequest request, List<MultipartFile> evidenceFiles);

  /** UC51: danh sách khiếu nại liên quan đến người dùng hiện tại. */
  PageResponse<ComplaintSummaryResponse> listMyComplaints(Long actorAccountId, Pageable pageable);

  /** UC51 / UC52: chi tiết khiếu nại (chỉ 2 bên liên quan hoặc Admin). */
  ComplaintDetailResponse getComplaintDetail(Long complaintId, AuthenticatedAccount actor);

  /** UC51 / UC52: bên liên quan gửi giải trình bổ sung (kèm bằng chứng tuỳ chọn). */
  ComplaintDetailResponse addStatement(
      Long complaintId,
      Long actorAccountId,
      SubmitComplaintStatementRequest request,
      List<MultipartFile> evidenceFiles);

  /** UC51 / UC52: bên liên quan bổ sung tệp bằng chứng. */
  ComplaintDetailResponse addEvidence(
      Long complaintId, Long actorAccountId, List<MultipartFile> evidenceFiles);

  /** UC52: hàng đợi khiếu nại của Admin (cũ nhất trước). */
  PageResponse<ComplaintSummaryResponse> listAdminComplaints(
      ComplaintStatus status, ComplaintType complaintType, Long labId, Pageable pageable);

  /** UC52: Admin yêu cầu một bên bổ sung thông tin/bằng chứng trong hạn 7 ngày. */
  ComplaintDetailResponse requestInformation(
      Long complaintId, RequestComplaintInformationRequest request, Long adminAccountId);

  /** UC52: Admin ra phán quyết giải quyết khiếu nại (hoàn tiền, miễn hoa hồng). */
  ComplaintDetailResponse resolveComplaint(
      Long complaintId, ResolveComplaintRequest request, Long adminAccountId);

  /** UC31 → UC51: tạo hoặc gộp khiếu nại PAYMENT_DISPUTE khi Photographer phản đối PAY_AT_LAB. */
  void openOrMergePayAtLabDispute(
      Long serviceOrderId, Long photographerAccountId, String reason);

  /** UC66 → UC51: tạo khiếu nại ITEM_CONDITION khi Film Lab từ chối yêu cầu trả hàng ký gửi. */
  void openConsignmentReturnComplaint(
      Long consignmentSaleId, Long buyerAccountId, String buyerReason, String labNote);

  /** UC52 job: chuyển các khiếu nại AWAITING_INFORMATION quá hạn về OPEN. */
  int processExpiredInformationRequests();
}
