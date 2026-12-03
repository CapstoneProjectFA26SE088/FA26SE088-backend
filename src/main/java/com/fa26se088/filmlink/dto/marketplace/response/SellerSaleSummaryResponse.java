package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import java.time.Instant;

/** Giao dịch bán thiết bị ký gửi của người bán (SCR-36). */
public record SellerSaleSummaryResponse(
    Long id,
    String saleCode,
    String itemName,
    ConsignmentSaleStatus status,
    Long itemPriceVnd,
    Long consignmentFeeVnd,
    Long commissionVnd,
    Long sellerPayoutVnd,
    Instant handedOverAt,
    Instant returnWindowEndsAt,
    PayoutStatus payoutStatus) {}
