package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.Size;

/**
 * Body tuỳ chọn khi xin link thanh toán VNPay của đơn. {@code returnUrl} là trang FE mà VNPay
 * chuyển trình duyệt về; phải nằm trong allowlist cấu hình.
 */
public record CreatePaymentLinkRequest(@Size(max = 500) String returnUrl) {}