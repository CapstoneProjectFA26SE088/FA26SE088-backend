package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.dto.marketplace.pricing.response.OfferEvaluationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckCode;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckResult;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.pricing.ReferencePriceMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.PriceExceptionReviewRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.ReferencePriceSnapshotRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.pricing.ConfidenceScoreCalculator;
import com.fa26se088.filmlink.service.marketplace.pricing.ConfidenceScoreCalculator.ConfidenceScoreResult;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine.RuleEvaluationInput;
import com.fa26se088.filmlink.service.marketplace.pricing.NonBlockingPricingRuleEngine.RuleEvaluationResult;
import com.fa26se088.filmlink.service.marketplace.pricing.PreIqrDeduplicator;
import com.fa26se088.filmlink.service.marketplace.pricing.PreIqrDeduplicator.DeduplicationResult;
import com.fa26se088.filmlink.service.marketplace.pricing.ProductMatcher;
import com.fa26se088.filmlink.service.marketplace.pricing.ProductMatcher.ProductMatchResult;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfigResolver;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceEngineService;
import com.fa26se088.filmlink.service.marketplace.pricing.StatisticalValuationCalculator;
import com.fa26se088.filmlink.service.marketplace.pricing.StatisticalValuationCalculator.StatisticalValuationResult;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Triển khai điều phối Reference Price Engine V4.0 (Layer 1 -> Layer 4).
 *
 * <p>Chạy chuỗi thuật toán: {@link ProductMatcher} -> {@link PreIqrDeduplicator} -> {@link
 * StatisticalValuationCalculator} -> {@link ConfidenceScoreCalculator} -> {@link
 * NonBlockingPricingRuleEngine}, sau đó lưu {@link ReferencePriceSnapshot} bất biến (append-only).
 */
@Service
@RequiredArgsConstructor
public class ReferencePriceEngineServiceImpl implements ReferencePriceEngineService {

  /** Các hạng mục kiểm định lỗi quang học/kính ống kính (áp dụng Delta_opt CLA, Algo 4). */
  private static final Set<ConditionCheckCode> OPTICAL_DEFECT_CODES =
      EnumSet.of(
          ConditionCheckCode.FUNGUS, ConditionCheckCode.HAZE, ConditionCheckCode.SCRATCHES);

  /** Các hạng mục cơ-điện cốt lõi; khi DEFECTIVE kèm hạng D sẽ suy ra PARTS_OR_REPAIR. */
  private static final Set<ConditionCheckCode> CRITICAL_FUNCTIONAL_CODES =
      EnumSet.of(
          ConditionCheckCode.SHUTTER,
          ConditionCheckCode.APERTURE,
          ConditionCheckCode.FOCUS_RING,
          ConditionCheckCode.MIRROR,
          ConditionCheckCode.FUNCTIONALITY);

  /**
   * Các hạng mục chức năng phi-thẩm mỹ; loại trừ {@code COSMETIC_CONDITION} (đã phản ánh trong
   * {@code Factor(Grade)}) và các hạng mục quang học (đã phản ánh trong {@code Delta_opt}).
   */
  private static final Set<ConditionCheckCode> NON_COSMETIC_FUNCTIONAL_CODES =
      EnumSet.of(
          ConditionCheckCode.SHUTTER,
          ConditionCheckCode.LIGHT_METERING,
          ConditionCheckCode.MIRROR,
          ConditionCheckCode.BATTERY_COMPARTMENT,
          ConditionCheckCode.LIGHT_SEALS,
          ConditionCheckCode.FRAME_COUNTER,
          ConditionCheckCode.APERTURE,
          ConditionCheckCode.FOCUS_RING,
          ConditionCheckCode.MOUNT,
          ConditionCheckCode.FUNCTIONALITY,
          ConditionCheckCode.COMPATIBILITY_MOUNT,
          ConditionCheckCode.EXPIRY_DATE,
          ConditionCheckCode.STORAGE_CONDITIONS,
          ConditionCheckCode.FACTORY_SEAL);

  private final ConsignmentItemRepository consignmentItemRepository;
  private final ConditionReportRepository conditionReportRepository;
  private final ConditionReportCheckRepository conditionReportCheckRepository;
  private final ReferencePriceSnapshotRepository snapshotRepository;
  private final PriceExceptionReviewRepository priceExceptionReviewRepository;
  private final LabAccessService labAccessService;
  private final ReferencePriceConfigResolver configResolver;
  private final ProductMatcher productMatcher;
  private final PreIqrDeduplicator preIqrDeduplicator;
  private final StatisticalValuationCalculator statisticalValuationCalculator;
  private final ConfidenceScoreCalculator confidenceScoreCalculator;
  private final NonBlockingPricingRuleEngine pricingRuleEngine;
  private final ReferencePriceMapper referencePriceMapper;
  private final Clock clock;

  /**
   * Đánh giá giá tham khảo V4.0 và lưu bản chụp bất biến cho thiết bị ký gửi (UC46 -> UC47, BR-51).
   */
  @Override
  @Transactional
  public ReferencePriceSnapshotResponse evaluateForItem(Long consignmentItemId) {
    ConsignmentItem item =
        consignmentItemRepository
            .findById(consignmentItemId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));

    ConditionReport report =
        conditionReportRepository
            .findByConsignmentItemId(consignmentItemId)
            .filter(r -> r.getConclusion() == ConditionConclusion.ACCEPTED)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONDITION_REPORT_REQUIRED_FOR_VALUATION,
                        "Thiết bị phải có biên bản kiểm định ACCEPTED trước khi tính giá tham khảo"
                            + " (BR-51)."));

    List<ConditionReportCheck> checks =
        conditionReportCheckRepository.findByIdConditionReportId(report.getId());

    boolean hasOpticalDefect = deriveOpticalDefect(checks);
    FunctionalStatus functionalStatus = deriveFunctionalStatus(report.getOverallGrade(), checks);

    ReferencePriceConfig config = configResolver.resolve();
    Instant now = clock.instant();

    // Layer 2: Product matching & strict price-space separation
    ProductMatchResult matchResult = productMatcher.match(item);

    // Layer 3A (Algo 2): Pre-IQR deduplication & decoupled PR-08 spam detection
    DeduplicationResult dedupResult =
        preIqrDeduplicator.deduplicate(
            matchResult.observations(), matchResult.priceSpaceUsed(), config);

    // Layer 3A & 3B (Algo 3 & 4): Quantiles, Tukey fences & condition-adjusted suggested price
    StatisticalValuationResult valuation =
        statisticalValuationCalculator.calculate(
            dedupResult.uniqueObservations(),
            report.getOverallGrade(),
            functionalStatus,
            hasOpticalDefect,
            config);

    // Layer 4A (Algo 5): Composite confidence score & tier
    ConfidenceScoreResult confidence =
        confidenceScoreCalculator.calculate(
            dedupResult.uniqueObservations(),
            matchResult.matchLevel(),
            matchResult.priceSpaceUsed(),
            config,
            now);

    // Layer 4B (Algo 6): Non-blocking full tag accumulation (no early return)
    RuleEvaluationResult ruleResult =
        pricingRuleEngine.evaluateSnapshotRules(
            new RuleEvaluationInput(
                dedupResult.uniqueCount(),
                confidence.confidenceTier(),
                matchResult.matchLevel(),
                valuation.dispersionRatio(),
                matchResult.askingPriceOnly(),
                dedupResult.flagPr08Spam(),
                valuation.partsOrRepairGuardrailTriggered(),
                matchResult.needsReviewFallbackUsed(),
                confidence.medianObservationAgeDays(),
                valuation.suggestedPriceVnd(),
                valuation.lowerSoftFenceVnd(),
                valuation.upperSoftFenceVnd(),
                valuation.lowerExtremeFenceVnd(),
                valuation.upperExtremeFenceVnd(),
                config));

    ReferencePriceSnapshot snapshot = new ReferencePriceSnapshot();
    snapshot.setConsignmentItemId(item.getId());
    snapshot.setConditionReportId(report.getId());
    snapshot.setPriceSpaceUsed(matchResult.priceSpaceUsed());
    snapshot.setMatchLevel(matchResult.matchLevel());
    snapshot.setRawSampleCount(dedupResult.rawCount());
    snapshot.setUniqueSampleCount(dedupResult.uniqueCount());
    snapshot.setDuplicateRatio(dedupResult.duplicateRatio());
    snapshot.setQ1Vnd(valuation.q1Vnd());
    snapshot.setQ2MedianVnd(valuation.q2MedianVnd());
    snapshot.setQ3Vnd(valuation.q3Vnd());
    snapshot.setIqrVnd(valuation.iqrVnd());
    snapshot.setLowerSoftFenceVnd(valuation.lowerSoftFenceVnd());
    snapshot.setUpperSoftFenceVnd(valuation.upperSoftFenceVnd());
    snapshot.setLowerExtremeFenceVnd(valuation.lowerExtremeFenceVnd());
    snapshot.setUpperExtremeFenceVnd(valuation.upperExtremeFenceVnd());
    snapshot.setDispersionRatio(valuation.dispersionRatio());
    snapshot.setSuggestedPriceVnd(valuation.suggestedPriceVnd());
    snapshot.setConfidenceScore(confidence.confidenceScore());
    snapshot.setConfidenceTier(confidence.confidenceTier());
    snapshot.setRuleTags(ruleResult.tagCodes());
    snapshot.setEngineVersion(config.engineVersion());
    snapshot.setConfigSnapshot(config.toSnapshotMap());
    snapshot.setComputedAt(now);

    ReferencePriceSnapshot saved = snapshotRepository.save(snapshot);
    queuePr08ReviewIfTriggered(saved);
    return referencePriceMapper.toSnapshotResponse(saved);
  }

  /**
   * Đánh giá giá tham khảo V4.0 cho thiết bị thuộc Film Lab đang đăng nhập (UC46 -> UC47, BR-51).
   */
  @Override
  @Transactional
  public ReferencePriceSnapshotResponse evaluateForLabItem(
      Long consignmentItemId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentItem item =
        consignmentItemRepository
            .findByIdWithBooking(consignmentItemId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
    }
    return evaluateForItem(consignmentItemId);
  }

  /** Đối chiếu mức giá đề xuất với snapshot bất biến đã lưu (UC47, Algo 6). */
  @Override
  @Transactional(readOnly = true)
  public OfferEvaluationResponse evaluateOfferAgainstSnapshot(
      Long snapshotId, Long proposedPriceVnd) {
    ReferencePriceSnapshot snapshot = requireSnapshot(snapshotId);
    RuleEvaluationResult ruleResult =
        pricingRuleEngine.evaluateOfferRules(snapshot, proposedPriceVnd);
    return referencePriceMapper.toOfferEvaluationResponse(
        snapshot, proposedPriceVnd, ruleResult.tagCodes());
  }

  /** Lấy thông tin bản chụp giá tham khảo theo {@code snapshotId}. */
  @Override
  @Transactional(readOnly = true)
  public ReferencePriceSnapshotResponse getSnapshot(Long snapshotId) {
    return referencePriceMapper.toSnapshotResponse(requireSnapshot(snapshotId));
  }

  /** Lấy bản chụp giá tham khảo theo {@code snapshotId} cho Film Lab sở hữu thiết bị (UC47). */
  @Override
  @Transactional(readOnly = true)
  public ReferencePriceSnapshotResponse getSnapshotForLab(
      Long snapshotId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ReferencePriceSnapshot snapshot = requireSnapshot(snapshotId);
    ConsignmentItem item =
        consignmentItemRepository
            .findByIdWithBooking(snapshot.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.REFERENCE_PRICE_SNAPSHOT_NOT_FOUND,
                        "Không tìm thấy bản chụp giá tham khảo #" + snapshotId + "."));
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.REFERENCE_PRICE_SNAPSHOT_NOT_FOUND,
          "Không tìm thấy bản chụp giá tham khảo #" + snapshotId + ".");
    }
    return referencePriceMapper.toSnapshotResponse(snapshot);
  }

  private void queuePr08ReviewIfTriggered(ReferencePriceSnapshot snapshot) {
    List<String> tags = snapshot.getRuleTags();
    String pr08 = PricingRuleCode.PR_08.getCode();
    if (tags == null || !tags.contains(pr08)) {
      return;
    }
    if (priceExceptionReviewRepository.existsByReferenceSnapshotIdAndTriggerRuleCode(
        snapshot.getId(), pr08)) {
      return;
    }
    PriceExceptionReview review = new PriceExceptionReview();
    review.setReferenceSnapshotId(snapshot.getId());
    review.setPriceOfferId(null);
    review.setTriggerRuleCode(pr08);
    review.setStatus(PriceExceptionReviewStatus.PENDING);
    priceExceptionReviewRepository.save(review);
  }

  private ReferencePriceSnapshot requireSnapshot(Long snapshotId) {
    return snapshotRepository
        .findById(snapshotId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.REFERENCE_PRICE_SNAPSHOT_NOT_FOUND,
                    "Không tìm thấy bản chụp giá tham khảo #" + snapshotId + "."));
  }

  private boolean deriveOpticalDefect(List<ConditionReportCheck> checks) {
    for (ConditionReportCheck check : checks) {
      if (check.getResult() == ConditionCheckResult.DEFECTIVE
          && check.getId() != null
          && OPTICAL_DEFECT_CODES.contains(check.getId().getCheckCode())) {
        return true;
      }
    }
    return false;
  }

  private FunctionalStatus deriveFunctionalStatus(
      ConditionGrade overallGrade, List<ConditionReportCheck> checks) {
    boolean hasCriticalFunctionalDefect = false;
    boolean hasNonCosmeticFunctionalDefect = false;

    for (ConditionReportCheck check : checks) {
      if (check.getResult() != ConditionCheckResult.DEFECTIVE || check.getId() == null) {
        continue;
      }
      ConditionCheckCode code = check.getId().getCheckCode();
      if (CRITICAL_FUNCTIONAL_CODES.contains(code)) {
        hasCriticalFunctionalDefect = true;
      }
      if (NON_COSMETIC_FUNCTIONAL_CODES.contains(code)) {
        hasNonCosmeticFunctionalDefect = true;
      }
    }

    if (overallGrade == ConditionGrade.D && hasCriticalFunctionalDefect) {
      return FunctionalStatus.PARTS_OR_REPAIR;
    }
    if (hasNonCosmeticFunctionalDefect) {
      return FunctionalStatus.MINOR_ISSUE;
    }
    return FunctionalStatus.WORKING;
  }
}
