package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminPaymentFilter;
import com.fa26se088.filmlink.dto.payment.response.AdminPaymentResponse;
import com.fa26se088.filmlink.dto.payment.response.PaymentGatewayEventResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** Quản trị sổ cái thanh toán, đối soát cổng và hoàn tiền thủ công cho Admin (SCR-58, UH-24). */
public interface AdminPaymentService {

  /** Tra cứu toàn bộ giao dịch thanh toán / hoàn tiền / nộp nợ toàn hệ thống có phân trang. */
  PageResponse<AdminPaymentResponse> searchPayments(
      AdminPaymentFilter filter, Pageable pageable, AuthenticatedAccount adminAccount);

  /**
   * UH-24, SCR-58: Admin hoàn tất khoản hoàn tiền thủ công ({@code AWAITING_MANUAL -> SUCCEEDED})
   * kèm file biên lai chuyển khoản ngân hàng.
   */
  AdminPaymentResponse completeManualRefund(
      Long paymentId, MultipartFile receipt, AuthenticatedAccount adminAccount);

  /** Xem danh sách sự kiện callback gốc (IPN / RETURN / QUERY) của một giao dịch. */
  List<PaymentGatewayEventResponse> getGatewayEvents(
      Long paymentId, AuthenticatedAccount adminAccount);
}
