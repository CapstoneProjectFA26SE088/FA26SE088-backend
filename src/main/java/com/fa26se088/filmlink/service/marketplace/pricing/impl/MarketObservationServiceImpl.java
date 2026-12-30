package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.BulkImportObservationsRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ImportMarketObservationItemRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.MarketObservationFilter;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.UpdateObservationEligibilityRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.BulkImportObservationsResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.MarketObservationResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.FunctionalStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.pricing.ReferencePriceMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.pricing.MarketPriceObservationRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.marketplace.pricing.AssetIdentityNormalizer;
import com.fa26se088.filmlink.service.marketplace.pricing.AssetIdentityNormalizer.NormalizedAssetResult;
import com.fa26se088.filmlink.service.marketplace.pricing.MarketObservationService;
import com.fa26se088.filmlink.service.marketplace.pricing.impl.ConditionReportValuationProfileExtractor.ConditionValuationProfile;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Triển khai {@link MarketObservationService}: nhập dữ liệu thị trường bên ngoài qua Layer 1
 * ({@link AssetIdentityNormalizer}), chống trùng lặp theo {@code (source_type, external_ref)}, tra
 * cứu phân trang và điều chỉnh {@code eligibility} có audit log.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MarketObservationServiceImpl implements MarketObservationService {

  private final MarketPriceObservationRepository observationRepository;
  private final ConsignmentItemRepository consignmentItemRepository;
  private final ConditionReportRepository conditionReportRepository;
  private final ConditionReportCheckRepository conditionReportCheckRepository;
  private final ConditionReportValuationProfileExtractor profileExtractor;
  private final FilmLabService filmLabService;
  private final AssetIdentityNormalizer assetIdentityNormalizer;
  private final ReferencePriceMapper referencePriceMapper;
  private final AuditLogService auditLogService;
  private final Clock clock;

  /**
   * Nhập hàng loạt quan sát giá thị trường bên ngoài (Layer 1, V4 Algo 1).
   *
   * <p>Mọi bản ghi đều đi qua {@link AssetIdentityNormalizer}; bản ghi nhiễu ({@code isNoise =
   * true}) tự động hạ xuống {@link ObservationEligibility#EXCLUDED}. Trùng {@code (sourceType,
   * externalRef)} sẽ được bỏ qua lũy đẳng mà không làm lỗi cả lô.
   */
  @Override
  @Transactional
  public BulkImportObservationsResponse importExternalObservations(
      BulkImportObservationsRequest request, Long adminAccountId) {
    List<ImportMarketObservationItemRequest> items = request.observations();
    Instant now = clock.instant();

    Set<String> seenBatchKeys = new HashSet<>();
    List<MarketPriceObservation> toSave = new ArrayList<>();
    int skippedDuplicateCount = 0;
    int noiseExcludedCount = 0;
    int comboFlaggedCount = 0;

    for (ImportMarketObservationItemRequest item : items) {
      String externalRef = stripToNull(item.externalRef());
      if (externalRef != null) {
        String dedupKey = item.sourceType().name() + "::" + externalRef;
        if (!seenBatchKeys.add(dedupKey)
            || observationRepository.existsBySourceTypeAndExternalRef(
                item.sourceType(), externalRef)) {
          skippedDuplicateCount++;
          continue;
        }
      }

      NormalizedAssetResult normalized =
          assetIdentityNormalizer.normalize(
              item.brand(),
              item.rawModel(),
              item.lensMount(),
              Boolean.TRUE.equals(item.isComboBundle()));

      ObservationEligibility resolvedEligibility =
          normalized.noise()
              ? ObservationEligibility.EXCLUDED
              : (item.eligibility() != null
                  ? item.eligibility()
                  : ObservationEligibility.ELIGIBLE);

      if (normalized.noise()) {
        noiseExcludedCount++;
      }
      if (normalized.comboBundle()) {
        comboFlaggedCount++;
      }

      MarketPriceObservation entity = new MarketPriceObservation();
      entity.setPriceSpace(item.priceSpace());
      entity.setSourceType(item.sourceType());
      entity.setExternalRef(externalRef);
      entity.setAssetType(item.assetType());
      entity.setBrand(normalized.normalizedBrand());
      entity.setRawModel(item.rawModel().strip());
      entity.setNormalizedModel(normalized.normalizedModel());
      entity.setVariant(stripToNull(item.variant()));
      entity.setLensMount(normalized.sanitizedLensMount());
      entity.setConditionGrade(item.conditionGrade());
      entity.setFunctionalStatus(
          item.functionalStatus() != null ? item.functionalStatus() : FunctionalStatus.WORKING);
      entity.setHasOpticalDefect(item.hasOpticalDefect());
      entity.setComboBundle(normalized.comboBundle());
      entity.setNoise(normalized.noise());
      entity.setEligibility(resolvedEligibility);
      entity.setObservedPriceVnd(item.observedPriceVnd());
      entity.setDistrict(stripToNull(item.district()));
      entity.setSellerHash(stripToNull(item.sellerHash()));
      entity.setObservedAt(item.observedAt() != null ? item.observedAt() : now);

      toSave.add(entity);
    }

    if (!toSave.isEmpty()) {
      observationRepository.saveAll(toSave);
    }

    int totalReceived = items.size();
    int importedCount = toSave.size();

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("totalReceived", totalReceived);
    auditAfter.put("importedCount", importedCount);
    auditAfter.put("skippedDuplicateCount", skippedDuplicateCount);
    auditAfter.put("noiseExcludedCount", noiseExcludedCount);
    auditAfter.put("comboFlaggedCount", comboFlaggedCount);
    if (adminAccountId != null) {
      auditAfter.put("adminAccountId", adminAccountId);
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.MARKET_OBSERVATIONS_IMPORTED,
            AuditTargetType.MARKET_PRICE_OBSERVATION,
            null,
            "Admin nhập "
                + importedCount
                + "/"
                + totalReceived
                + " quan sát giá thị trường bên ngoài",
            null,
            auditAfter));

    return new BulkImportObservationsResponse(
        totalReceived,
        importedCount,
        skippedDuplicateCount,
        noiseExcludedCount,
        comboFlaggedCount);
  }

  /** Tìm kiếm và phân trang quan sát giá thị trường theo bộ lọc quản trị. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<MarketObservationResponse> searchObservations(
      MarketObservationFilter filter, Pageable pageable) {
    Specification<MarketPriceObservation> spec = buildSpecification(filter);
    Page<MarketObservationResponse> page =
        observationRepository.findAll(spec, pageable).map(referencePriceMapper::toObservationResponse);
    return PageResponse.from(page);
  }

  /** Cập nhật {@code eligibility} của một quan sát giá thị trường kèm audit log trước/sau. */
  @Override
  @Transactional
  public MarketObservationResponse updateEligibility(
      Long observationId, UpdateObservationEligibilityRequest request, Long adminAccountId) {
    MarketPriceObservation observation =
        observationRepository
            .findById(observationId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.MARKET_OBSERVATION_NOT_FOUND,
                        "Không tìm thấy bản ghi quan sát giá thị trường #"
                            + observationId
                            + "."));

    ObservationEligibility previous = observation.getEligibility();
    observation.setEligibility(request.eligibility());
    MarketPriceObservation saved = observationRepository.save(observation);

    String reason = stripToNull(request.reason());
    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("eligibility", saved.getEligibility().name());
    if (reason != null) {
      auditAfter.put("reason", reason);
    }
    if (adminAccountId != null) {
      auditAfter.put("adminAccountId", adminAccountId);
    }

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.MARKET_OBSERVATION_ELIGIBILITY_UPDATED,
            AuditTargetType.MARKET_PRICE_OBSERVATION,
            saved.getId(),
            reason != null
                ? "Admin đổi eligibility quan sát #"
                    + saved.getId()
                    + " sang "
                    + saved.getEligibility().name()
                    + ": "
                    + reason
                : "Admin đổi eligibility quan sát #"
                    + saved.getId()
                    + " sang "
                    + saved.getEligibility().name(),
            Map.of("eligibility", previous.name()),
            auditAfter));

    return referencePriceMapper.toObservationResponse(saved);
  }

  /**
   * Internal Data Flywheel (UC63/UC64): nạp lũy đẳng quan sát {@code SOLD_TRANSACTION /
   * INTERNAL_SALE} trong transaction độc lập ({@code REQUIRES_NEW}) sau khi bàn giao commit.
   */
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordCompletedSaleObservation(
      Long saleId, Long consignmentItemId, Long soldPriceVnd, Instant completedAt) {
    if (observationRepository.findByConsignmentSaleId(saleId).isPresent()) {
      log.debug(
          "[ReferencePriceFlywheel] Bỏ qua saleId={} vì quan sát INTERNAL_SALE đã tồn tại.",
          saleId);
      return;
    }

    Optional<ConsignmentItem> itemOpt =
        consignmentItemRepository.findByIdWithBooking(consignmentItemId);
    if (itemOpt.isEmpty()) {
      log.warn(
          "[ReferencePriceFlywheel] Không tìm thấy consignmentItemId={} cho saleId={}; bỏ qua"
              + " flywheel.",
          consignmentItemId,
          saleId);
      return;
    }
    ConsignmentItem item = itemOpt.get();

    ConditionReport report =
        conditionReportRepository
            .findByConsignmentItemId(consignmentItemId)
            .filter(r -> r.getConclusion() == ConditionConclusion.ACCEPTED)
            .orElse(null);
    List<ConditionReportCheck> checks =
        report != null
            ? conditionReportCheckRepository.findByIdConditionReportId(report.getId())
            : List.of();
    ConditionValuationProfile profile = profileExtractor.extract(report, checks);

    String rawModel = resolveFlywheelRawModel(item, report);
    NormalizedAssetResult normalized =
        assetIdentityNormalizer.normalize(
            item.getBrand(), rawModel, item.getLensMount(), item.isComboBundle());

    String labDistrict = resolveLabDistrict(item.getBooking().getFilmLabId());
    ObservationEligibility eligibility =
        (report != null && profile.overallGrade() != null)
            ? ObservationEligibility.ELIGIBLE
            : ObservationEligibility.NEEDS_REVIEW;

    MarketPriceObservation observation = new MarketPriceObservation();
    observation.setPriceSpace(PriceSpaceType.SOLD_TRANSACTION);
    observation.setSourceType(PriceObservationSource.INTERNAL_SALE);
    observation.setConsignmentSaleId(saleId);
    observation.setAssetType(item.getItemType());
    observation.setBrand(normalized.normalizedBrand());
    observation.setRawModel(rawModel);
    observation.setNormalizedModel(normalized.normalizedModel());
    observation.setVariant(stripToNull(item.getVariant()));
    observation.setLensMount(normalized.sanitizedLensMount());
    observation.setConditionGrade(profile.overallGrade());
    observation.setFunctionalStatus(profile.functionalStatus());
    observation.setHasOpticalDefect(profile.hasOpticalDefect());
    observation.setComboBundle(normalized.comboBundle());
    observation.setNoise(false);
    observation.setEligibility(eligibility);
    observation.setObservedPriceVnd(soldPriceVnd);
    observation.setDistrict(labDistrict);
    observation.setObservedAt(completedAt);

    MarketPriceObservation saved = observationRepository.save(observation);
    log.info(
        "[ReferencePriceFlywheel] Đã nạp quan sát SOLD_TRANSACTION #{} từ saleId={}"
            + " (itemId={}, model={}, grade={}, priceVnd={}, eligibility={}).",
        saved.getId(),
        saleId,
        consignmentItemId,
        saved.getNormalizedModel(),
        saved.getConditionGrade(),
        soldPriceVnd,
        eligibility);
  }

  /**
   * 7-Day Return Invalidation (BR-56): hạ {@code eligibility = EXCLUDED} cho quan sát {@code
   * INTERNAL_SALE} của giao dịch đã được chấp nhận trả hàng trong transaction độc lập.
   */
  @Override
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void excludeReturnedSaleObservation(Long saleId, Long returnRequestId, Instant returnedAt) {
    Optional<MarketPriceObservation> observationOpt =
        observationRepository.findByConsignmentSaleId(saleId);
    if (observationOpt.isEmpty()) {
      log.debug(
          "[ReferencePriceFlywheel] Không có quan sát INTERNAL_SALE cho saleId={} khi xử lý"
              + " returnRequestId={}.",
          saleId,
          returnRequestId);
      return;
    }

    MarketPriceObservation observation = observationOpt.get();
    if (observation.getEligibility() == ObservationEligibility.EXCLUDED) {
      return;
    }

    ObservationEligibility previous = observation.getEligibility();
    observation.setEligibility(ObservationEligibility.EXCLUDED);
    MarketPriceObservation saved = observationRepository.save(observation);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("eligibility", ObservationEligibility.EXCLUDED.name());
    auditAfter.put("reason", "BR-56_RETURN_ACCEPTED");
    auditAfter.put("saleId", saleId);
    auditAfter.put("returnRequestId", returnRequestId);
    auditAfter.put("returnedAt", returnedAt.toString());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.MARKET_OBSERVATION_ELIGIBILITY_UPDATED,
            AuditTargetType.MARKET_PRICE_OBSERVATION,
            saved.getId(),
            "Tự động loại trừ quan sát INTERNAL_SALE #"
                + saved.getId()
                + " do giao dịch #"
                + saleId
                + " được chấp nhận trả hàng #"
                + returnRequestId
                + " (BR-56)",
            Map.of("eligibility", previous.name()),
            auditAfter));

    log.info(
        "[ReferencePriceFlywheel] Đã hạ eligibility=EXCLUDED cho quan sát #{} (saleId={},"
            + " returnRequestId={}, previous={}).",
        saved.getId(),
        saleId,
        returnRequestId,
        previous);
  }

  private static String resolveFlywheelRawModel(ConsignmentItem item, ConditionReport report) {
    String modelName = stripToNull(item.getModelName());
    if (modelName != null) {
      return modelName;
    }
    if (report != null) {
      String corrected = stripToNull(report.getCorrectedItemName());
      if (corrected != null) {
        return corrected;
      }
    }
    return item.getItemName().strip();
  }

  private String resolveLabDistrict(Long filmLabId) {
    if (filmLabId == null) {
      return null;
    }
    List<FilmLabBriefResponse> briefs = filmLabService.getLabBriefs(List.of(filmLabId));
    if (briefs == null || briefs.isEmpty()) {
      return null;
    }
    return stripToNull(briefs.getFirst().district());
  }

  private Specification<MarketPriceObservation> buildSpecification(MarketObservationFilter filter) {
    return (root, query, cb) -> {
      if (filter == null) {
        return cb.conjunction();
      }
      List<Predicate> predicates = new ArrayList<>();
      if (filter.sourceType() != null) {
        predicates.add(cb.equal(root.get("sourceType"), filter.sourceType()));
      }
      if (filter.priceSpace() != null) {
        predicates.add(cb.equal(root.get("priceSpace"), filter.priceSpace()));
      }
      if (filter.eligibility() != null) {
        predicates.add(cb.equal(root.get("eligibility"), filter.eligibility()));
      }
      if (filter.isNoise() != null) {
        predicates.add(cb.equal(root.get("noise"), filter.isNoise()));
      }
      if (filter.isComboBundle() != null) {
        predicates.add(cb.equal(root.get("comboBundle"), filter.isComboBundle()));
      }
      if (filter.brand() != null && !filter.brand().isBlank()) {
        String pattern = "%" + filter.brand().strip().toLowerCase(Locale.ROOT) + "%";
        predicates.add(cb.like(cb.lower(root.get("brand")), pattern));
      }
      if (filter.normalizedModel() != null && !filter.normalizedModel().isBlank()) {
        String pattern = "%" + filter.normalizedModel().strip().toLowerCase(Locale.ROOT) + "%";
        predicates.add(cb.like(cb.lower(root.get("normalizedModel")), pattern));
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static String stripToNull(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.strip();
  }
}
