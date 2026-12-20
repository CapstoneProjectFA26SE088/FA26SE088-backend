package com.fa26se088.filmlink.dto.payment.request;

import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.time.Instant;

/** Bộ lọc sổ cái giao dịch thanh toán / hoàn tiền toàn hệ thống cho Admin (SCR-58, UH-24). */
public record AdminPaymentFilter(
    String transactionCode,
    Long serviceOrderId,
    Long consignmentSaleId,
    Long commissionDebtId,
    Long counterpartyAccountId,
    PaymentPurpose purpose,
    PaymentDirection direction,
    PaymentMethod method,
    PaymentStatus status,
    Instant from,
    Instant to) {}
