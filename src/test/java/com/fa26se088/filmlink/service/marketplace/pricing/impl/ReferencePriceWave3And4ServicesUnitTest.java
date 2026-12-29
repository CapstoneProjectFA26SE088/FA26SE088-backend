package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.BulkImportObservationsRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ImportMarketObservationItemRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ReviewPriceExceptionRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.BulkImportObservationsResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.PriceExceptionReviewResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheckId;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckCode;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionCheckResult;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.ReferencePriceSnapshot;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.pricing.ReferencePriceMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.MarketPriceObservationRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.PriceExceptionReviewRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.ReferencePriceSnapshotRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleCompletedEvent;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleReturnedEvent;
import com.fa26se088.filmlink.service.marketplace.pricing.MarketObservationService;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfigResolver;
import com.fa26se088.filmlink.service.marketplace.pricing.listener.MarketObservationEventListener;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Kiểm thử đơn vị Waves 3 &amp; 4: điều phối ReferencePriceEngineService, bulk import Chợ Tốt,
 * Internal Data Flywheel (bao gồm correctedItemName &amp; fixed-lens whitelist), 7-Day Return
 * Invalidation, fail-safe listener và Admin PriceExceptionReviewService.
 */
@ExtendWith(MockitoExtension.class)
class ReferencePriceWave3And4ServicesUnitTest {

  private static final Instant NOW = Instant.parse("2026-12-29T08:00:00Z");

  @Mock private ConsignmentItemRepository consignmentItemRepository;
  @Mock private ConditionReportRepository conditionReportRepository;
  @Mock private ConditionReportCheckRepository conditionReportCheckRepository;
  @Mock private MarketPriceObservationRepository observationRepository;
  @Mock private ReferencePriceSnapshotRepository snapshotRepository;
  @Mock private PriceExceptionReviewRepository reviewRepository;
  @Mock private LabAccessService labAccessService;
  @Mock private FilmLabService filmLabService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private MarketObservationService mockMarketObservationService;

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final AssetIdentityNormalizerImpl normalizer = new AssetIdentityNormalizerImpl();
  private final ConditionReportValuationProfileExtractor profileExtractor =
      new ConditionReportValuationProfileExtractor();
  private final ReferencePriceMapper mapper = new ReferencePriceMapper();

  private ReferencePriceEngineServiceImpl engineService;
  private MarketObservationServiceImpl observationService;
  private PriceExceptionReviewServiceImpl reviewService;

  @BeforeEach
  void setUp() {
    lenient().when(systemParameterService.getInteger(any())).thenReturn(null);
    lenient().when(systemParameterService.getDecimal(any())).thenReturn(null);
    lenient().when(systemParameterService.getString(any())).thenReturn(null);
    ReferencePriceConfigResolver configResolver =
        new ReferencePriceConfigResolver(systemParameterService, new ReferencePriceProperties());
    ProductMatcherImpl matcher = new ProductMatcherImpl(observationRepository, normalizer);
    engineService =
        new ReferencePriceEngineServiceImpl(
            consignmentItemRepository,
            conditionReportRepository,
            conditionReportCheckRepository,
            snapshotRepository,
            reviewRepository,
            labAccessService,
            configResolver,
            profileExtractor,
            matcher,
            new PreIqrDeduplicatorImpl(),
            new StatisticalValuationCalculatorImpl(),
            new ConfidenceScoreCalculatorImpl(),
            new NonBlockingPricingRuleEngineImpl(),
            mapper,
            clock);
    observationService =
        new MarketObservationServiceImpl(
            observationRepository,
            consignmentItemRepository,
            conditionReportRepository,
            conditionReportCheckRepository,
            profileExtractor,
            filmLabService,
            normalizer,
            mapper,
            auditLogService,
            clock);
    reviewService =
        new PriceExceptionReviewServiceImpl(
            reviewRepository, snapshotRepository, mapper, auditLogService, clock);
  }

  @Test
  @DisplayName("TC-W3-01 Engine orchestrates Layers 2-4, saves snapshot, auto-queues PR-08 review, rejects missing ACCEPTED report")
  void tcW301_evaluateForItem_orchestratesFullPipelineAndQueuesPr08() {
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 101L);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Canon AE-1 Program");
    item.setBrand("Canon");
    item.setModelName("AE-1 Program");
    item.setNormalizedModel("AE1PROGRAM");
    item.setLensMount("FD");

    // Missing ACCEPTED report -> CONDITION_REPORT_REQUIRED_FOR_VALUATION
    when(consignmentItemRepository.findById(101L)).thenReturn(Optional.of(item));
    when(conditionReportRepository.findByConsignmentItemId(101L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> engineService.evaluateForItem(101L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.CONDITION_REPORT_REQUIRED_FOR_VALUATION);

    // Now provide ACCEPTED Grade B report + spammy Chợ Tốt ASKING cohort (4 identical + 2 distinct -> ratio 0.50, 3 same-seller dupes -> PR-08!)
    ConditionReport report = new ConditionReport();
    ReflectionTestUtils.setField(report, "id", 201L);
    report.setConsignmentItemId(101L);
    report.setConclusion(ConditionConclusion.ACCEPTED);
    report.setOverallGrade(ConditionGrade.B);
    when(conditionReportRepository.findByConsignmentItemId(101L)).thenReturn(Optional.of(report));
    when(conditionReportCheckRepository.findByIdConditionReportId(201L)).thenReturn(List.of());

    List<MarketPriceObservation> spamCohort =
        List.of(
            askingObs(1L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spam-seller", 0),
            askingObs(2L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spam-seller", 1),
            askingObs(3L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spam-seller", 2),
            askingObs(4L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spam-seller", 3),
            askingObs(5L, "CANON", "AE1PROGRAM", "Quận 3", 3_800_000L, "user-2", 4),
            askingObs(6L, "CANON", "AE1PROGRAM", "Phú Nhuận", 4_100_000L, "user-3", 5));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                anyList(),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(List.of(ObservationEligibility.ELIGIBLE)),
                eq(false)))
        .thenReturn(spamCohort);

    when(snapshotRepository.save(any(ReferencePriceSnapshot.class)))
        .thenAnswer(
            inv -> {
              ReferencePriceSnapshot s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 5001L);
              return s;
            });
    when(reviewRepository.existsByReferenceSnapshotIdAndTriggerRuleCode(5001L, "PR-08"))
        .thenReturn(false);

    ReferencePriceSnapshotResponse response = engineService.evaluateForItem(101L);

    assertThat(response.id()).isEqualTo(5001L);
    assertThat(response.block()).isFalse();
    assertThat(response.rawSampleCount()).isEqualTo(6);
    assertThat(response.uniqueSampleCount()).isEqualTo(3);
    assertThat(response.q2MedianVnd()).isEqualTo(3_800_000L);
    assertThat(response.ruleTags()).contains("PR-07", "PR-08");

    ArgumentCaptor<PriceExceptionReview> reviewCaptor =
        ArgumentCaptor.forClass(PriceExceptionReview.class);
    verify(reviewRepository).save(reviewCaptor.capture());
    assertThat(reviewCaptor.getValue().getReferenceSnapshotId()).isEqualTo(5001L);
    assertThat(reviewCaptor.getValue().getTriggerRuleCode()).isEqualTo("PR-08");
    assertThat(reviewCaptor.getValue().getStatus()).isEqualTo(PriceExceptionReviewStatus.PENDING);
  }

  @Test
  @DisplayName("TC-W3-02 Bulk import runs Layer 1 normalization, excludes noise, deduplicates externalRef, and audits")
  void tcW302_bulkImportChoTot_normalizesExcludesNoiseAndDeduplicates() {
    ImportMarketObservationItemRequest validCanon =
        new ImportMarketObservationItemRequest(
            PriceObservationSource.CHOTOT,
            PriceSpaceType.ASKING_LISTING,
            "CT-1001",
            ConsignmentItemType.CAMERA_BODY,
            "Canon",
            "Máy ảnh film Canon AE-1 Program body đẹp",
            null,
            "FD",
            ConditionGrade.B,
            FunctionalStatus.WORKING,
            false,
            false,
            ObservationEligibility.ELIGIBLE,
            3_800_000L,
            "Quận 1",
            "hash-1",
            NOW.minus(Duration.ofDays(2)));
    ImportMarketObservationItemRequest dupInBatch =
        new ImportMarketObservationItemRequest(
            PriceObservationSource.CHOTOT,
            PriceSpaceType.ASKING_LISTING,
            "CT-1001",
            ConsignmentItemType.CAMERA_BODY,
            "Canon",
            "Canon AE-1 Program",
            null,
            "FD",
            null,
            null,
            null,
            false,
            null,
            3_800_000L,
            "Quận 1",
            "hash-1",
            NOW);
    ImportMarketObservationItemRequest noiseHandycam =
        new ImportMarketObservationItemRequest(
            PriceObservationSource.CHOTOT,
            PriceSpaceType.ASKING_LISTING,
            "CT-1002",
            ConsignmentItemType.CAMERA_BODY,
            "Sony",
            "Máy quay Sony Handycam MiniDV",
            null,
            null,
            null,
            null,
            null,
            false,
            ObservationEligibility.ELIGIBLE,
            1_200_000L,
            "Quận 10",
            "hash-2",
            NOW);
    ImportMarketObservationItemRequest comboCanon =
        new ImportMarketObservationItemRequest(
            PriceObservationSource.CHOTOT,
            PriceSpaceType.ASKING_LISTING,
            "CT-1003",
            ConsignmentItemType.CAMERA_BODY,
            "Canon",
            "Canon AE-1 + lens 50mm f1.8",
            null,
            "FD",
            null,
            null,
            null,
            false,
            ObservationEligibility.ELIGIBLE,
            4_500_000L,
            "Quận 3",
            "hash-3",
            NOW);

    when(observationRepository.existsBySourceTypeAndExternalRef(any(), any())).thenReturn(false);

    BulkImportObservationsResponse res =
        observationService.importExternalObservations(
            new BulkImportObservationsRequest(
                List.of(validCanon, dupInBatch, noiseHandycam, comboCanon)),
            99L);

    assertThat(res.totalReceived()).isEqualTo(4);
    assertThat(res.importedCount()).isEqualTo(3);
    assertThat(res.skippedDuplicateCount()).isEqualTo(1);
    assertThat(res.noiseExcludedCount()).isEqualTo(1);
    assertThat(res.comboFlaggedCount()).isEqualTo(1);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<MarketPriceObservation>> savedCaptor = ArgumentCaptor.forClass(List.class);
    verify(observationRepository).saveAll(savedCaptor.capture());
    List<MarketPriceObservation> saved = savedCaptor.getValue();
    assertThat(saved).hasSize(3);
    assertThat(saved.get(0).getNormalizedModel()).isEqualTo("AE1PROGRAM");
    assertThat(saved.get(0).getEligibility()).isEqualTo(ObservationEligibility.ELIGIBLE);
    assertThat(saved.get(1).isNoise()).isTrue();
    assertThat(saved.get(1).getEligibility()).isEqualTo(ObservationEligibility.EXCLUDED);
    assertThat(saved.get(2).isComboBundle()).isTrue();

    ArgumentCaptor<AuditEntry> auditCaptor = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(auditCaptor.capture());
    assertThat(auditCaptor.getValue().action()).isEqualTo(AuditAction.MARKET_OBSERVATIONS_IMPORTED);
  }

  @Test
  @DisplayName("TC-W4-01 MarketObservationEventListener isolates flywheel/return exceptions so customer flow never fails")
  void tcW401_eventListener_swallowsRuntimeExceptionsForBothEvents() {
    MarketObservationEventListener listener =
        new MarketObservationEventListener(mockMarketObservationService);

    doThrow(new RuntimeException("DB hiccup"))
        .when(mockMarketObservationService)
        .recordCompletedSaleObservation(10L, 20L, 4_000_000L, NOW);
    doThrow(new RuntimeException("DB hiccup"))
        .when(mockMarketObservationService)
        .excludeReturnedSaleObservation(10L, 30L, NOW);

    // Must NOT rethrow
    listener.onConsignmentSaleCompleted(new ConsignmentSaleCompletedEvent(10L, 20L, 4_000_000L, NOW));
    listener.onConsignmentSaleReturned(new ConsignmentSaleReturnedEvent(10L, 30L, NOW));

    verify(mockMarketObservationService)
        .recordCompletedSaleObservation(10L, 20L, 4_000_000L, NOW);
    verify(mockMarketObservationService).excludeReturnedSaleObservation(10L, 30L, NOW);
  }

  @Test
  @DisplayName("TC-W4-02 Internal Data Flywheel resolves correctedItemName, honors fixed-lens whitelist, and is idempotent")
  void tcW402_flywheelRecordCompletedSale_usesCorrectedNameWhitelistAndIdempotency() {
    ConsignmentBooking booking = new ConsignmentBooking();
    booking.setFilmLabId(7L);

    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 300L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Máy phim cũ của bố"); // inaccurate seller title
    item.setBrand("Konica");
    item.setModelName(null); // missing modelName
    item.setLensMount("FIXED");
    item.setComboBundle(true); // accidentally marked combo despite fixed-lens Konica C35 EF

    ConditionReport report = new ConditionReport();
    ReflectionTestUtils.setField(report, "id", 400L);
    report.setConsignmentItemId(300L);
    report.setConclusion(ConditionConclusion.ACCEPTED);
    report.setOverallGrade(ConditionGrade.A);
    report.setCorrectedItemName("Konica C35 EF");

    ConditionReportCheck fungus = new ConditionReportCheck();
    fungus.setId(new ConditionReportCheckId(400L, ConditionCheckCode.FUNGUS));
    fungus.setResult(ConditionCheckResult.DEFECTIVE);

    when(observationRepository.findByConsignmentSaleId(900L)).thenReturn(Optional.empty());
    when(consignmentItemRepository.findByIdWithBooking(300L)).thenReturn(Optional.of(item));
    when(conditionReportRepository.findByConsignmentItemId(300L)).thenReturn(Optional.of(report));
    when(conditionReportCheckRepository.findByIdConditionReportId(400L))
        .thenReturn(List.of(fungus));
    when(filmLabService.getLabBriefs(List.of(7L)))
        .thenReturn(List.of(new FilmLabBriefResponse(7L, "Lab A", "1 Le Loi", "Quận 1", "TP.HCM")));
    when(observationRepository.save(any(MarketPriceObservation.class)))
        .thenAnswer(
            inv -> {
              MarketPriceObservation o = inv.getArgument(0);
              ReflectionTestUtils.setField(o, "id", 7001L);
              return o;
            });

    observationService.recordCompletedSaleObservation(900L, 300L, 2_200_000L, NOW);

    ArgumentCaptor<MarketPriceObservation> obsCaptor =
        ArgumentCaptor.forClass(MarketPriceObservation.class);
    verify(observationRepository).save(obsCaptor.capture());
    MarketPriceObservation saved = obsCaptor.getValue();

    assertThat(saved.getPriceSpace()).isEqualTo(PriceSpaceType.SOLD_TRANSACTION);
    assertThat(saved.getSourceType()).isEqualTo(PriceObservationSource.INTERNAL_SALE);
    assertThat(saved.getConsignmentSaleId()).isEqualTo(900L);
    assertThat(saved.getRawModel()).isEqualTo("Konica C35 EF");
    assertThat(saved.getNormalizedModel()).isEqualTo("C35EF");
    assertThat(saved.isComboBundle()).isFalse(); // fixed-lens whitelist override!
    assertThat(saved.getLensMount()).isNull(); // sanitized for fixed-lens!
    assertThat(saved.getConditionGrade()).isEqualTo(ConditionGrade.A);
    assertThat(saved.getFunctionalStatus()).isEqualTo(FunctionalStatus.WORKING);
    assertThat(saved.getHasOpticalDefect()).isTrue();
    assertThat(saved.getDistrict()).isEqualTo("Quận 1");
    assertThat(saved.getEligibility()).isEqualTo(ObservationEligibility.ELIGIBLE);
    assertThat(saved.getObservedPriceVnd()).isEqualTo(2_200_000L);

    // Idempotent second call when observation already exists
    when(observationRepository.findByConsignmentSaleId(900L)).thenReturn(Optional.of(saved));
    observationService.recordCompletedSaleObservation(900L, 300L, 2_200_000L, NOW);
    verify(observationRepository).save(any()); // still only 1 save total
  }

  @Test
  @DisplayName("TC-W4-03 7-Day Return Invalidation downgrades INTERNAL_SALE to EXCLUDED with audit and is idempotent")
  void tcW403_excludeReturnedSaleObservation_downgradesToExcludedIdempotently() {
    MarketPriceObservation obs = new MarketPriceObservation();
    ReflectionTestUtils.setField(obs, "id", 7001L);
    obs.setConsignmentSaleId(900L);
    obs.setEligibility(ObservationEligibility.ELIGIBLE);

    when(observationRepository.findByConsignmentSaleId(900L)).thenReturn(Optional.of(obs));
    when(observationRepository.save(any(MarketPriceObservation.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    observationService.excludeReturnedSaleObservation(900L, 55L, NOW);

    assertThat(obs.getEligibility()).isEqualTo(ObservationEligibility.EXCLUDED);
    verify(auditLogService).recordSuccess(any(AuditEntry.class));

    // Second call is a no-op because already EXCLUDED
    observationService.excludeReturnedSaleObservation(900L, 55L, NOW);
    verify(observationRepository).save(any()); // still only once
  }

  @Test
  @DisplayName("TC-W4-04 PriceExceptionReviewService transitions PENDING -> FLAGGED/ACKNOWLEDGED with audit and blocks reset to PENDING")
  void tcW404_reviewException_transitionsStatusAuditsAndRejectsPending() {
    assertThatThrownBy(
            () ->
                reviewService.reviewException(
                    1L, new ReviewPriceExceptionRequest(PriceExceptionReviewStatus.PENDING, "nope"), 99L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VALIDATION_ERROR);
    verify(reviewRepository, never()).save(any());

    PriceExceptionReview review = new PriceExceptionReview();
    ReflectionTestUtils.setField(review, "id", 1L);
    review.setReferenceSnapshotId(5001L);
    review.setPriceOfferId(88L);
    review.setTriggerRuleCode("PR-02");
    review.setStatus(PriceExceptionReviewStatus.PENDING);

    ReferencePriceSnapshot snap = new ReferencePriceSnapshot();
    ReflectionTestUtils.setField(snap, "id", 5001L);
    snap.setConsignmentItemId(101L);
    snap.setSuggestedPriceVnd(3_800_000L);
    snap.setRuleTags(List.of("PR-07"));

    when(reviewRepository.findById(1L)).thenReturn(Optional.of(review));
    when(reviewRepository.save(any(PriceExceptionReview.class))).thenAnswer(inv -> inv.getArgument(0));
    when(snapshotRepository.findById(5001L)).thenReturn(Optional.of(snap));

    PriceExceptionReviewResponse res =
        reviewService.reviewException(
            1L,
            new ReviewPriceExceptionRequest(
                PriceExceptionReviewStatus.FLAGGED, "Giá chào cao gấp 3 lần thị trường."),
            99L);

    assertThat(res.status()).isEqualTo(PriceExceptionReviewStatus.FLAGGED);
    assertThat(res.reviewedByAccountId()).isEqualTo(99L);
    assertThat(res.reviewedAt()).isEqualTo(NOW);
    assertThat(res.adminNotes()).isEqualTo("Giá chào cao gấp 3 lần thị trường.");
    assertThat(res.consignmentItemId()).isEqualTo(101L);
    verify(auditLogService).recordSuccess(any(AuditEntry.class));
  }

  @Test
  @DisplayName("TC-W3-08 Bare evaluateForItem does not emit false PR-01/PR-02 when Grade A suggested price exceeds raw Grade C/B fences")
  void tcW308_evaluateForItem_gradeAOverGradeCSamples_noFalseFenceTagsOnSnapshot() {
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 102L);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Minolta SRT 101");
    item.setBrand("Minolta");
    item.setModelName("SRT 101");
    item.setNormalizedModel("SRT101");

    ConditionReport report = new ConditionReport();
    ReflectionTestUtils.setField(report, "id", 202L);
    report.setConsignmentItemId(102L);
    report.setConclusion(ConditionConclusion.ACCEPTED);
    report.setOverallGrade(ConditionGrade.A);

    MarketPriceObservation srt1 = askingObs(11L, "MINOLTA", "SRT101", "Quận 1", 1_100_000L, null, 0);
    srt1.setConditionGrade(ConditionGrade.C);
    MarketPriceObservation srt2 = askingObs(12L, "MINOLTA", "SRT101", "Quận 3", 1_200_000L, null, 0);
    srt2.setConditionGrade(null);
    srt2.setEligibility(ObservationEligibility.NEEDS_REVIEW);

    when(consignmentItemRepository.findById(102L)).thenReturn(Optional.of(item));
    when(conditionReportRepository.findByConsignmentItemId(102L)).thenReturn(Optional.of(report));
    when(conditionReportCheckRepository.findByIdConditionReportId(202L)).thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                anyList(),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(List.of(ObservationEligibility.ELIGIBLE)),
                eq(false)))
        .thenReturn(List.of(srt1));
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(List.of(ObservationEligibility.ELIGIBLE, ObservationEligibility.NEEDS_REVIEW)),
                eq(false)))
        .thenReturn(List.of(srt1, srt2));
    when(snapshotRepository.save(any(ReferencePriceSnapshot.class)))
        .thenAnswer(
            inv -> {
              ReferencePriceSnapshot s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 5002L);
              return s;
            });

    ReferencePriceSnapshotResponse response = engineService.evaluateForItem(102L);

    assertThat(response.q1Vnd()).isEqualTo(1_125_000L);
    assertThat(response.q2MedianVnd()).isEqualTo(1_150_000L);
    assertThat(response.q3Vnd()).isEqualTo(1_175_000L);
    assertThat(response.upperExtremeFenceVnd()).isEqualTo(1_325_000L);
    assertThat(response.suggestedPriceVnd()).isEqualTo(1_491_597L);
    assertThat(response.ruleTags()).containsExactlyInAnyOrder("PR-03", "PR-07", "PR-10");
    assertThat(response.ruleTags()).doesNotContain("PR-01", "PR-02");
  }

  private static MarketPriceObservation askingObs(
      Long id,
      String brand,
      String model,
      String district,
      long priceVnd,
      String sellerHash,
      long ageDays) {
    MarketPriceObservation o = new MarketPriceObservation();
    ReflectionTestUtils.setField(o, "id", id);
    o.setAssetType(ConsignmentItemType.CAMERA_BODY);
    o.setPriceSpace(PriceSpaceType.ASKING_LISTING);
    o.setEligibility(ObservationEligibility.ELIGIBLE);
    o.setBrand(brand);
    o.setNormalizedModel(model);
    o.setDistrict(district);
    o.setObservedPriceVnd(priceVnd);
    o.setSellerHash(sellerHash);
    o.setObservedAt(NOW.minus(Duration.ofDays(ageDays)));
    o.setConditionGrade(ConditionGrade.B);
    o.setFunctionalStatus(FunctionalStatus.WORKING);
    o.setHasOpticalDefect(false);
    o.setNoise(false);
    o.setComboBundle(false);
    return o;
  }
}
