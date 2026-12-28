package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.payment.request.DisputePayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.request.RecordOrderPayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;

/** UC31: điều phối ghi nhận, xác nhận và phản đối thu tiền tại lab ({@code PAY_AT_LAB}) của đơn dịch vụ. */
public interface OrderPayAtLabService {

  /** UC31: chủ lab ghi nhận đã thu tiền mặt/chuyển khoản tại quầy cho đơn {@code PAY_AT_LAB}. */
  PayAtLabCollectionResponse recordCollection(
      Long ownerAccountId, Long orderId, RecordOrderPayAtLabRequest request);

  /** UC31: Photographer xác nhận bản ghi thu tiền tại lab. */
  PayAtLabCollectionResponse confirmCollection(Long photographerAccountId, Long orderId);

  /** UC31: Photographer phản đối bản ghi thu tiền tại lab (tự tạo khiếu nại PAYMENT_DISPUTE). */
  PayAtLabCollectionResponse disputeCollection(
      Long photographerAccountId, Long orderId, DisputePayAtLabRequest request);
}
