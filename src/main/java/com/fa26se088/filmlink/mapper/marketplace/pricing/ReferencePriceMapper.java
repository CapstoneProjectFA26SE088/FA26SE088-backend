package com.fa26se088.filmlink.mapper.marketplace.pricing;

import com.fa26se088.filmlink.dto.marketplace.pricing.response.MarketObservationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.OfferEvaluationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.PriceExceptionReviewResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Mapper viết tay chuyển đổi thực thể Reference Price Engine sang Response DTO (R2). */
@Component
public class ReferencePriceMapper {

  /** Chuyển {@link ReferencePriceSnapshot} sang {@link ReferencePriceSnapshotResponse}. */
  public ReferencePriceSnapshotResponse toSnapshotResponse(ReferencePriceSnapshot snapshot) {
    List<String> tags =
        snapshot.getRuleTags() == null ? List.of() : List.copyOf(snapshot.getRuleTags());
    boolean requiresJustification = tags.contains(PricingRuleCode.PR_02.getCode());
    Map<String, Object> config =
        snapshot.getConfigSnapshot() == null
            ? Map.of()
            : Map.copyOf(snapshot.getConfigSnapshot());
    return new ReferencePriceSnapshotResponse(
        snapshot.getId(),
        snapshot.getConsignmentItemId(),
        snapshot.getConditionReportId(),
        snapshot.getPriceSpaceUsed(),
        snapshot.getMatchLevel(),
        snapshot.getRawSampleCount(),
        snapshot.getUniqueSampleCount(),
        snapshot.getDuplicateRatio(),
        snapshot.getQ1Vnd(),
        snapshot.getQ2MedianVnd(),
        snapshot.getQ3Vnd(),
        snapshot.getIqrVnd(),
        snapshot.getLowerSoftFenceVnd(),
        snapshot.getUpperSoftFenceVnd(),
        snapshot.getLowerExtremeFenceVnd(),
        snapshot.getUpperExtremeFenceVnd(),
        snapshot.getDispersionRatio(),
        snapshot.getSuggestedPriceVnd(),
        snapshot.getConfidenceScore(),
        snapshot.getConfidenceTier(),
        tags,
        false,
        requiresJustification,
        snapshot.getEngineVersion(),
        config,
        snapshot.getComputedAt());
  }

  /** Tạo {@link OfferEvaluationResponse} từ snapshot và tập mã quy tắc đã tích lũy. */
  public OfferEvaluationResponse toOfferEvaluationResponse(
      ReferencePriceSnapshot snapshot, Long proposedPriceVnd, List<String> evaluatedTags) {
    List<String> tags = evaluatedTags == null ? List.of() : List.copyOf(evaluatedTags);
    boolean requiresExceptionReason = tags.contains(PricingRuleCode.PR_02.getCode());
    return new OfferEvaluationResponse(
        snapshot.getId(),
        proposedPriceVnd,
        false,
        requiresExceptionReason,
        tags,
        snapshot.getConfidenceTier(),
        snapshot.getLowerSoftFenceVnd(),
        snapshot.getUpperSoftFenceVnd(),
        snapshot.getLowerExtremeFenceVnd(),
        snapshot.getUpperExtremeFenceVnd());
  }

  /** Chuyển {@link MarketPriceObservation} sang {@link MarketObservationResponse}. */
  public MarketObservationResponse toObservationResponse(MarketPriceObservation entity) {
    return new MarketObservationResponse(
        entity.getId(),
        entity.getPriceSpace(),
        entity.getSourceType(),
        entity.getExternalRef(),
        entity.getConsignmentSaleId(),
        entity.getAssetType(),
        entity.getBrand(),
        entity.getRawModel(),
        entity.getNormalizedModel(),
        entity.getVariant(),
        entity.getLensMount(),
        entity.getConditionGrade(),
        entity.getFunctionalStatus(),
        entity.getHasOpticalDefect(),
        entity.isComboBundle(),
        entity.isNoise(),
        entity.getEligibility(),
        entity.getObservedPriceVnd(),
        entity.getDistrict(),
        entity.getSellerHash(),
        entity.getObservedAt(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  /**
   * Chuyển {@link PriceExceptionReview} và {@link ReferencePriceSnapshot} tương ứng (có thể {@code
   * null}) sang {@link PriceExceptionReviewResponse}.
   */
  public PriceExceptionReviewResponse toExceptionReviewResponse(
      PriceExceptionReview review, ReferencePriceSnapshot snapshot) {
    List<String> tags =
        snapshot == null || snapshot.getRuleTags() == null
            ? List.of()
            : List.copyOf(snapshot.getRuleTags());
    return new PriceExceptionReviewResponse(
        review.getId(),
        review.getReferenceSnapshotId(),
        snapshot != null ? snapshot.getConsignmentItemId() : null,
        review.getPriceOfferId(),
        review.getTriggerRuleCode(),
        review.getStatus(),
        review.getLabJustification(),
        review.getAdminNotes(),
        review.getReviewedByAccountId(),
        review.getReviewedAt(),
        review.getCreatedAt(),
        snapshot != null ? snapshot.getSuggestedPriceVnd() : null,
        snapshot != null ? snapshot.getQ1Vnd() : null,
        snapshot != null ? snapshot.getQ3Vnd() : null,
        snapshot != null ? snapshot.getConfidenceScore() : null,
        snapshot != null ? snapshot.getConfidenceTier() : null,
        tags);
  }
}
