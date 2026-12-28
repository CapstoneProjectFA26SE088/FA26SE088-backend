package com.fa26se088.filmlink.service.marketplace;

import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentReturnRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectConsignmentReturnRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentReturnRequestResponse;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** Quản lý yêu cầu trả hàng ký gửi trong cửa sổ 7 ngày (UC66, BR-56). */
public interface ConsignmentReturnService {

  /** Người mua gửi yêu cầu trả hàng ký gửi kèm 2–10 ảnh bằng chứng (UC66). */
  ConsignmentReturnRequestResponse createReturnRequest(
      Long saleId,
      CreateConsignmentReturnRequest request,
      List<MultipartFile> photos,
      AuthenticatedAccount buyerAccount);

  /** Film Lab xem danh sách yêu cầu trả hàng ký gửi thuộc lab của mình (UC66). */
  Page<ConsignmentReturnRequestResponse> listLabReturnRequests(
      ConsignmentReturnRequestStatus status, Pageable pageable, AuthenticatedAccount ownerAccount);

  /** Film Lab chấp nhận yêu cầu trả hàng: hoàn tiền người mua, miễn phí lab & huỷ payout chưa trả (BR-56). */
  ConsignmentReturnRequestResponse acceptReturnRequest(
      Long returnRequestId, AuthenticatedAccount ownerAccount);

  /** Film Lab từ chối yêu cầu trả hàng -> ESCALATED và mở khiếu nại ITEM_CONDITION (UC66, BR-47). */
  ConsignmentReturnRequestResponse rejectReturnRequest(
      Long returnRequestId,
      RejectConsignmentReturnRequest request,
      AuthenticatedAccount ownerAccount);

  /** Film Lab xác nhận đã nhận lại thiết bị từ người mua -> COMPLETED, item AWAITING_COLLECTION. */
  ConsignmentReturnRequestResponse completeReturnRequest(
      Long returnRequestId, AuthenticatedAccount ownerAccount);

  /**
   * Callback từ domain {@code moderation} (tầng 4) khi Admin phán quyết khiếu nại {@code
   * ITEM_CONDITION} của giao dịch ký gửi: đồng ý thì chuyển {@code ACCEPTED} + hoàn tiền, bác bỏ
   * thì chuyển {@code REJECTED}.
   */
  void handleComplaintResolved(
      Long consignmentSaleId,
      boolean upheld,
      Long refundAmountVnd,
      String resolutionReason,
      Long adminAccountId);
}
