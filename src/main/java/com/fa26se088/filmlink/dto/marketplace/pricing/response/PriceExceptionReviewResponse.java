package com.fa26se088.filmlink.dto.marketplace.pricing.response;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Phản hồi chi tiết bản ghi rà soát ngoại lệ giá ({@code PR-02} / {@code PR-08}) kèm ngữ cảnh rút
 * gọn từ bản chụp giá tham khảo bất biến.
 */
public record PriceExceptionReviewResponse(
    Long id,
    Long referenceSnapshotId,
    Long consignmentItemId,
    Long priceOfferId,
    String triggerRuleCode,
    PriceExceptionReviewStatus status,
    String labJustification,
    String adminNotes,
    Long reviewedByAccountId,
    Instant reviewedAt,
    Instant createdAt,
    Long suggestedPriceVnd,
    Long q1Vnd,
    Long q3Vnd,
    BigDecimal confidenceScore,
    ConfidenceTier confidenceTier,
    List<String> ruleTags) {}
