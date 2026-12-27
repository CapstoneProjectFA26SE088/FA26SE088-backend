package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.repository.marketplace.pricing.MarketPriceObservationRepository;
import com.fa26se088.filmlink.service.marketplace.pricing.AssetIdentityNormalizer;
import com.fa26se088.filmlink.service.marketplace.pricing.ProductMatcher;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 2 (V4 Algo 1): khớp sản phẩm 3 tầng, tách biệt tuyệt đối {@code
 * SOLD_TRANSACTION} và {@code ASKING_LISTING}, hỗ trợ fallback khởi động lạnh {@code NEEDS_REVIEW}
 * ({@code PR-10}) khi mẫu {@code ELIGIBLE} ít hơn 3.
 */
@Component
@RequiredArgsConstructor
public class ProductMatcherImpl implements ProductMatcher {

  private static final int MIN_PREFERRED_SAMPLES = 3;

  private final MarketPriceObservationRepository observationRepository;
  private final AssetIdentityNormalizer assetIdentityNormalizer;

  @Override
  public ProductMatchResult match(ConsignmentItem item) {
    String targetBrand = normalizeUpper(item.getBrand());
    String targetModel = resolveNormalizedModel(item);
    String targetMount = normalizeUpper(item.getLensMount());

    // 1. Ưu tiên không gian SOLD_TRANSACTION (ELIGIBLE)
    TierMatch soldEligible =
        matchInPriceSpace(
            item,
            PriceSpaceType.SOLD_TRANSACTION,
            List.of(ObservationEligibility.ELIGIBLE),
            targetBrand,
            targetModel,
            targetMount);
    if (soldEligible.observations().size() >= MIN_PREFERRED_SAMPLES) {
      return new ProductMatchResult(
          PriceSpaceType.SOLD_TRANSACTION,
          soldEligible.level(),
          soldEligible.observations(),
          false,
          false);
    }

    // 2. Nếu SOLD_TRANSACTION (ELIGIBLE) chưa đủ 3 mẫu, thử bổ sung NEEDS_REVIEW trong SOLD
    TierMatch soldWithReview =
        matchInPriceSpace(
            item,
            PriceSpaceType.SOLD_TRANSACTION,
            List.of(ObservationEligibility.ELIGIBLE, ObservationEligibility.NEEDS_REVIEW),
            targetBrand,
            targetModel,
            targetMount);
    if (soldWithReview.observations().size() >= MIN_PREFERRED_SAMPLES) {
      return new ProductMatchResult(
          PriceSpaceType.SOLD_TRANSACTION,
          soldWithReview.level(),
          soldWithReview.observations(),
          false,
          containsNeedsReview(soldWithReview.observations()));
    }

    // 3. Fallback sang ASKING_LISTING (ELIGIBLE) — tuyệt đối không trộn SOLD với ASKING
    TierMatch askEligible =
        matchInPriceSpace(
            item,
            PriceSpaceType.ASKING_LISTING,
            List.of(ObservationEligibility.ELIGIBLE),
            targetBrand,
            targetModel,
            targetMount);
    if (askEligible.observations().size() >= MIN_PREFERRED_SAMPLES) {
      return new ProductMatchResult(
          PriceSpaceType.ASKING_LISTING,
          askEligible.level(),
          askEligible.observations(),
          true,
          false);
    }

    // 4. Cold-start fallback sang ASKING_LISTING (ELIGIBLE + NEEDS_REVIEW) -> gắn PR-07 & PR-10
    TierMatch askWithReview =
        matchInPriceSpace(
            item,
            PriceSpaceType.ASKING_LISTING,
            List.of(ObservationEligibility.ELIGIBLE, ObservationEligibility.NEEDS_REVIEW),
            targetBrand,
            targetModel,
            targetMount);
    if (!askWithReview.observations().isEmpty()
        && askWithReview.observations().size() >= soldWithReview.observations().size()) {
      return new ProductMatchResult(
          PriceSpaceType.ASKING_LISTING,
          askWithReview.level(),
          askWithReview.observations(),
          true,
          containsNeedsReview(askWithReview.observations()));
    }

    // 5. Nếu vẫn còn 1-2 mẫu SOLD thì giữ nguyên không gian SOLD (sẽ được đánh LOW confidence)
    if (!soldWithReview.observations().isEmpty()) {
      return new ProductMatchResult(
          PriceSpaceType.SOLD_TRANSACTION,
          soldWithReview.level(),
          soldWithReview.observations(),
          false,
          containsNeedsReview(soldWithReview.observations()));
    }

    return new ProductMatchResult(
        PriceSpaceType.ASKING_LISTING, MatchLevel.NONE, List.of(), true, false);
  }

  private TierMatch matchInPriceSpace(
      ConsignmentItem item,
      PriceSpaceType priceSpace,
      List<ObservationEligibility> eligibilities,
      String targetBrand,
      String targetModel,
      String targetMount) {
    List<MarketPriceObservation> candidates =
        observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                item.getItemType(), priceSpace, eligibilities, item.isComboBundle());
    if (candidates.isEmpty()) {
      return new TierMatch(MatchLevel.NONE, List.of());
    }

    // Level 1: EXACT_MODEL (cùng brand + normalizedModel)
    if (targetModel != null) {
      List<MarketPriceObservation> exact =
          candidates.stream()
              .filter(
                  obs ->
                      matchesBrandIfPresent(targetBrand, obs.getBrand())
                          && targetModel.equals(normalizeUpper(obs.getNormalizedModel())))
              .toList();
      if (!exact.isEmpty()) {
        return new TierMatch(MatchLevel.EXACT_MODEL, exact);
      }
    }

    // Level 2: COMPARABLE_VARIANT (cùng brand + cùng lensMount nếu có, hoặc cùng brand)
    if (targetBrand != null) {
      List<MarketPriceObservation> comparable;
      if (targetMount != null) {
        comparable =
            candidates.stream()
                .filter(
                    obs ->
                        targetBrand.equals(normalizeUpper(obs.getBrand()))
                            && targetMount.equals(normalizeUpper(obs.getLensMount())))
                .toList();
      } else {
        comparable =
            candidates.stream()
                .filter(obs -> targetBrand.equals(normalizeUpper(obs.getBrand())))
                .toList();
      }
      if (!comparable.isEmpty()) {
        return new TierMatch(MatchLevel.COMPARABLE_VARIANT, comparable);
      }
    }

    // Level 3: FALLBACK_CATEGORY (cùng assetType)
    return new TierMatch(MatchLevel.FALLBACK_CATEGORY, candidates);
  }

  private boolean matchesBrandIfPresent(String targetBrand, String obsBrand) {
    if (targetBrand == null) {
      return true;
    }
    return targetBrand.equals(normalizeUpper(obsBrand));
  }

  private boolean containsNeedsReview(List<MarketPriceObservation> observations) {
    return observations.stream()
        .anyMatch(obs -> obs.getEligibility() == ObservationEligibility.NEEDS_REVIEW);
  }

  private String resolveNormalizedModel(ConsignmentItem item) {
    if (item.getNormalizedModel() != null && !item.getNormalizedModel().isBlank()) {
      return normalizeUpper(item.getNormalizedModel());
    }
    String raw =
        item.getModelName() != null && !item.getModelName().isBlank()
            ? item.getModelName()
            : item.getItemName();
    return assetIdentityNormalizer.normalizeModelName(item.getBrand(), raw);
  }

  private String normalizeUpper(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    return raw.strip().toUpperCase(Locale.ROOT);
  }

  private record TierMatch(MatchLevel level, List<MarketPriceObservation> observations) {}
}
