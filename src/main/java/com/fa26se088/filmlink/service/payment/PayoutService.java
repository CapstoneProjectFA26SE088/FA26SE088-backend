package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.payment.request.AdminPayoutFilter;
import com.fa26se088.filmlink.dto.payment.request.FailPayoutRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdatePayoutAccountRequest;
import com.fa26se088.filmlink.dto.payment.response.PayoutAccountResponse;
import com.fa26se088.filmlink.dto.payment.response.PayoutResponse;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** Chi trả cho Film Lab và người bán ký gửi (UC35, UC36, UC64, BR-31, BR-45, BR-46, UH-24). */
public interface PayoutService {

  /** BR-46: gom hoa hồng ONLINE đã qua thời gian re-scan thành đợt chi trả {@code PENDING}. */
  int generateDuePayouts();

  /** UC64, BR-54: tạo đợt chi trả {@code PENDING} cho người bán ký gửi sau khi hết hạn đổi trả. */
  boolean createSellerPayoutIfAbsent(
      Long sellerAccountId, Long consignmentSaleId, long amountVnd);

  /**
   * UC64, BR-54: tạo đợt chi trả {@code PENDING} cho Film Lab đối với khoản phí ký gửi ({@code
   * consignment_fee_vnd}) của giao dịch ký gửi thanh toán {@code ONLINE} sau khi hết hạn đổi trả.
   * Idempotent theo {@code (consignmentSaleId, FILM_LAB)}.
   */
  boolean createLabConsignmentFeePayoutIfAbsent(
      Long filmLabId, Long consignmentSaleId, long consignmentFeeVnd);

  /** Tài khoản ngân hàng nhận tiền cá nhân của người bán ký gửi (UC64). */
  PayoutAccountResponse getMyPersonalPayoutAccount(AuthenticatedAccount account);

  /** Khai báo hoặc cập nhật tài khoản ngân hàng nhận tiền cá nhân (UC64). */
  PayoutAccountResponse updateMyPersonalPayoutAccount(
      UpdatePayoutAccountRequest request, AuthenticatedAccount account);

  /** UC35, BR-31: Admin ghi nhận đã chuyển khoản kèm biên lai, đợt chi trả sang {@code PAID}. */
  PayoutResponse markPaid(Long payoutId, MultipartFile receipt, AuthenticatedAccount adminAccount);

  /** UH-24: Admin ghi nhận chuyển khoản thất bại kèm lý do ({@code PENDING -> FAILED}). */
  PayoutResponse markFailed(
      Long payoutId, FailPayoutRequest request, AuthenticatedAccount adminAccount);

  /** UH-24: Admin đặt lại đợt chi trả thất bại về {@code PENDING} sau khi người nhận cập nhật STK. */
  PayoutResponse retryPayout(Long payoutId, AuthenticatedAccount adminAccount);

  /** Tài khoản nhận tiền của lab mà chủ lab đang đăng nhập sở hữu. */
  PayoutAccountResponse getMyPayoutAccount(AuthenticatedAccount ownerAccount);

  /** Tạo mới hoặc cập nhật tài khoản nhận tiền của lab. */
  PayoutAccountResponse updateMyPayoutAccount(
      UpdatePayoutAccountRequest request, AuthenticatedAccount ownerAccount);

  /** Lịch sử chi trả của lab mà chủ lab đang đăng nhập sở hữu. */
  Page<PayoutResponse> getMyLabPayouts(Pageable pageable, AuthenticatedAccount ownerAccount);

  /** UC64: người bán ký gửi xem các đợt chi trả dành cho mình, mới nhất trước. */
  Page<PayoutResponse> getMySellerPayouts(Pageable pageable, AuthenticatedAccount account);

  /** UC36: Admin giám sát toàn bộ đợt chi trả, lọc theo trạng thái. */
  Page<PayoutResponse> getAllPayouts(
      PayoutStatus status, Pageable pageable, AuthenticatedAccount adminAccount);

  /** UC36: Admin giám sát toàn bộ đợt chi trả với bộ lọc mở rộng. */
  Page<PayoutResponse> getAllPayouts(
      AdminPayoutFilter filter, Pageable pageable, AuthenticatedAccount adminAccount);

  /** Chi tiết một đợt chi trả: Admin hoặc chủ lab / người bán nhận tiền. */
  PayoutResponse getPayoutById(Long payoutId, AuthenticatedAccount account);

  /** UC64: trạng thái đợt chi trả của từng giao dịch ký gửi (chỉ giao dịch đã có payout). */
  Map<Long, PayoutStatus> getPayoutStatusBySaleIds(Collection<Long> consignmentSaleIds);

  /**
   * UC66, BR-56: huỷ / loại bỏ các khoản giải ngân chưa chi trả (phí lab và phần người bán) khi
   * giao dịch ký gửi bị hoàn trả. Trả về danh sách ID các đợt chi trả đã ở trạng thái {@code PAID}
   * (nếu có) để tầng gọi ghi cảnh báo điều chỉnh và thông báo Admin.
   */
  java.util.List<Long> cancelUnpaidPayoutsForReturnedSale(Long consignmentSaleId);
}
