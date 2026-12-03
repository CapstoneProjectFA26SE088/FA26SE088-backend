package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleCancellationReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import java.time.Instant;

/** Giao dịch mua thiết bị ký gửi, người mua xem (trang kết quả VNPay). */
public record BuyerSaleResponse(
    Long id,
    String saleCode,
    ConsignmentSaleStatus status,
    BuyerSaleListingBrief listing,
    Long listingId,
    String listingTitle,
    String thumbnailUrl,
    Long filmLabId,
    String labName,
    ConsignmentPaymentMethod paymentMethod,
    ConsignmentHandoverMethod handoverMethod,
    Long totalVnd,
    Instant paymentDueAt,
    Instant handedOverAt,
    ConsignmentSaleCancellationReason cancellationReason) {}
