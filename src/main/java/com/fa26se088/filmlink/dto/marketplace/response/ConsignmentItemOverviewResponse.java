package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;

/** Thiết bị ký gửi trong danh sách của người bán hoặc của lab (SCR-35, SCR-37). */
public record ConsignmentItemOverviewResponse(
    Long id,
    String itemName,
    ConsignmentItemType itemType,
    ConsignmentItemStatus status,
    ConsignmentClosingReason closingReason,
    Long filmLabId,
    String labName,
    Long sellerAccountId,
    String sellerName,
    ConditionGrade grade,
    Long desiredPriceVnd,
    Long agreedPriceVnd,
    PendingOfferResponse pendingOffer,
    ListingBriefResponse listing,
    Long listingId,
    ConsignmentListingStatus listingStatus,
    ConsignmentSaleStatus saleStatus,
    Long sellerPayoutVnd) {}
