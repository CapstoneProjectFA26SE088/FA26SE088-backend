package com.fa26se088.filmlink.dto.marketplace.response;

import java.time.Instant;

/**
 * Phản hồi lịch sử chốt giá ký gửi theo phiên bản bất biến ({@code consignment_price_agreements},
 * UC47, UC48, BR-52).
 */
public record ConsignmentPriceAgreementResponse(
    Long id,
    Long consignmentItemId,
    Short versionNumber,
    Long agreedPriceVnd,
    Long priceOfferId,
    Long referenceSnapshotId,
    Long agreedByLabAccountId,
    Long agreedBySellerAccountId,
    Instant agreedAt) {}
