package com.fa26se088.filmlink.service.marketplace;

import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentPurchaseRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConsignmentHandoverRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/** Mua thiết bị ký gửi, bàn giao, chia doanh thu và tạo Payout người bán (F-22, UC62–UC64). */
public interface ConsignmentSaleService {

  /** Người mua đặt mua thiết bị ONLINE, khoá tin đăng sang LOCKED và trả link VNPay (UC62). */
  ConsignmentSaleResponse createPurchase(
      Long listingId,
      CreateConsignmentPurchaseRequest request,
      String clientIp,
      AuthenticatedAccount buyerAccount);

  /** Chủ Lab bàn giao thiết bị kèm ảnh bằng chứng, chia tiền và ghi hoa hồng (UC63, UC64). */
  ConsignmentSaleResponse recordHandover(
      Long saleId,
      RecordConsignmentHandoverRequest request,
      List<MultipartFile> photos,
      AuthenticatedAccount ownerAccount);

  /**
   * UC64, BR-54: tạo đợt chi trả {@code PENDING} cho người bán đối với các giao dịch đã qua thời
   * hạn yêu cầu trả hàng. Idempotent theo giao dịch.
   */
  int generateDueSellerPayouts();

  /**
   * UC62, UH-46: giao dịch {@code AWAITING_PAYMENT} quá hạn thanh toán chuyển {@code CANCELLED}
   * ({@code PAYMENT_EXPIRED}), tin đăng {@code LOCKED} trở về {@code ON_SALE}. Idempotent; trả số
   * giao dịch đã xử lý.
   */
  int expireUnpaidSales();

  /** P-13: người mua huỷ giao dịch ở trạng thái {@code AWAITING_HANDOVER}; hoàn tiền nếu ONLINE. */
  ConsignmentSaleResponse cancelSaleByBuyer(
      Long saleId, CancelConsignmentRequest request, AuthenticatedAccount buyerAccount);

  /** P-13: chủ Lab huỷ giao dịch ở trạng thái {@code AWAITING_HANDOVER}; hoàn tiền nếu ONLINE. */
  ConsignmentSaleResponse cancelSaleByLab(
      Long saleId, CancelConsignmentRequest request, AuthenticatedAccount ownerAccount);

  /**
   * BR-50, P-13: chủ Lab báo thiết bị bị mất hoặc hư hỏng tại Lab -> {@code LOST_OR_DAMAGED}; gỡ
   * tin đăng (nếu có) và huỷ + hoàn tiền giao dịch đang mở (nếu có).
   */
  ConsignmentItemResponse markItemLostOrDamaged(
      Long itemId, CancelConsignmentRequest request, AuthenticatedAccount ownerAccount);
}
