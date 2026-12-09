package com.fa26se088.filmlink.dto.marketplace.request;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Yêu cầu tạo giao dịch mua thiết bị ký gửi (UC62). {@code returnUrl} (tuỳ chọn) là trang FE mà
 * VNPay chuyển trình duyệt về; phải nằm trong allowlist cấu hình.
 */
public record CreateConsignmentPurchaseRequest(
    @NotNull UUID idempotencyKey,
    @NotNull ConsignmentPaymentMethod paymentMethod,
    @NotNull ConsignmentHandoverMethod handoverMethod,
    @Size(max = 500) String returnUrl) {

  public CreateConsignmentPurchaseRequest(
      UUID idempotencyKey,
      ConsignmentPaymentMethod paymentMethod,
      ConsignmentHandoverMethod handoverMethod) {
    this(idempotencyKey, paymentMethod, handoverMethod, null);
  }
}
