package com.fa26se088.filmlink.dto.marketplace.pricing.response;

import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ConfidenceTier;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Phản hồi bản chụp giá tham khảo (advisory only — {@code block} luôn là {@code false} theo chính
 * sách [D], V4 Algo 6).
 */
public record ReferencePriceSnapshotResponse(
    Long id,
    Long consignmentItemId,
    Long conditionReportId,
    PriceSpaceType priceSpaceUsed,
    MatchLevel matchLevel,
    Integer rawSampleCount,
    Integer uniqueSampleCount,
    BigDecimal duplicateRatio,
    Long q1Vnd,
    Long q2MedianVnd,
    Long q3Vnd,
    Long iqrVnd,
    Long lowerSoftFenceVnd,
    Long upperSoftFenceVnd,
    Long lowerExtremeFenceVnd,
    Long upperExtremeFenceVnd,
    BigDecimal dispersionRatio,
    Long suggestedPriceVnd,
    BigDecimal confidenceScore,
    ConfidenceTier confidenceTier,
    List<String> ruleTags,
    boolean block,
    boolean requiresJustification,
    String engineVersion,
    Map<String, Object> configSnapshot,
    Instant computedAt) {}
