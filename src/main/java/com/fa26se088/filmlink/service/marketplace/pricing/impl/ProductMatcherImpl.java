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

  private static final List<ObservationEligibility> ELIGIBLE_ONLY =
      List.of(ObservationEligibility.ELIGIBLE);
  private static final List<ObservationEligibility> ELIGIBLE_AND_REVIEW =
      List.of(ObservationEligibility.ELIGIBLE, ObservationEligibility.NEEDS_REVIEW);
  private static final List<MatchLevel> MATCH_TIERS =
      List.of(MatchLevel.EXACT_MODEL, MatchLevel.COMPARABLE_VARIANT, MatchLevel.FALLBACK_CATEGORY);

  private final MarketPriceObservationRepository observationRepository;
  private final AssetIdentityNormalizer assetIdentityNormalizer;

  @Override
  public ProductMatchResult match(ConsignmentItem item) {
    String targetBrand = normalizeUpper(item.getBrand());
    String targetModel = resolveNormalizedModel(item);
    String targetMount = normalizeUpper(item.getLensMount());

    CandidateCache cache = new CandidateCache(item);

    // Ưu tiên tầng khớp trước (EXACT_MODEL -> COMPARABLE_VARIANT -> FALLBACK_CATEGORY);
    // trong cùng một tầng khớp, luôn ưu tiên SOLD_TRANSACTION trước ASKING_LISTING (tuyệt đối không
    // trộn hai không gian giá và không để FALLBACK_CATEGORY của model khác lấn át EXACT_MODEL).
    for (MatchLevel tier : MATCH_TIERS) {
      if (tier == MatchLevel.EXACT_MODEL && targetModel == null) {
        continue;
      }
      if (tier == MatchLevel.COMPARABLE_VARIANT && targetBrand == null) {
        continue;
      }

      // 1. SOLD_TRANSACTION (ELIGIBLE) >= 3
      List<MarketPriceObservation> soldEligible =
          filterForTier(cache.soldEligible(), tier, targetBrand, targetModel, targetMount);
      if (soldEligible.size() >= MIN_PREFERRED_SAMPLES) {
        return new ProductMatchResult(
            PriceSpaceType.SOLD_TRANSACTION, tier, soldEligible, false, false);
      }

      // 2. SOLD_TRANSACTION (ELIGIBLE + NEEDS_REVIEW) >= 3
      List<MarketPriceObservation> soldWithReview =
          filterForTier(cache.soldWithReview(), tier, targetBrand, targetModel, targetMount);
      if (soldWithReview.size() >= MIN_PREFERRED_SAMPLES) {
        return new ProductMatchResult(
            PriceSpaceType.SOLD_TRANSACTION,
            tier,
            soldWithReview,
            false,
            containsNeedsReview(soldWithReview));
      }

      // 3. ASKING_LISTING (ELIGIBLE) >= 3
      List<MarketPriceObservation> askEligible =
          filterForTier(cache.askEligible(), tier, targetBrand, targetModel, targetMount);
      if (askEligible.size() >= MIN_PREFERRED_SAMPLES) {
        return new ProductMatchResult(
            PriceSpaceType.ASKING_LISTING, tier, askEligible, true, false);
      }

      // 4. Cold-start ASKING_LISTING (ELIGIBLE + NEEDS_REVIEW) khi nhiều hơn hoặc bằng SOLD cùng tầng
      List<MarketPriceObservation> askWithReview =
          filterForTier(cache.askWithReview(), tier, targetBrand, targetModel, targetMount);
      if (!askWithReview.isEmpty() && askWithReview.size() >= soldWithReview.size()) {
        return new ProductMatchResult(
            PriceSpaceType.ASKING_LISTING,
            tier,
            askWithReview,
            true,
            containsNeedsReview(askWithReview));
      }

      // 5. Giữ lại 1-2 mẫu SOLD cùng tầng nếu nhiều hơn ASKING cùng tầng
      if (!soldWithReview.isEmpty()) {
        return new ProductMatchResult(
            PriceSpaceType.SOLD_TRANSACTION,
            tier,
            soldWithReview,
            false,
            containsNeedsReview(soldWithReview));
      }
    }

    return new ProductMatchResult(
        PriceSpaceType.ASKING_LISTING, MatchLevel.NONE, List.of(), true, false);
  }

  private List<MarketPriceObservation> filterForTier(
      List<MarketPriceObservation> candidates,
      MatchLevel tier,
      String targetBrand,
      String targetModel,
      String targetMount) {
    if (candidates.isEmpty()) {
      return List.of();
    }
    return switch (tier) {
      case EXACT_MODEL ->
          candidates.stream()
              .filter(
                  obs ->
                      matchesBrandIfPresent(targetBrand, obs.getBrand())
                          && targetModel.equals(normalizeUpper(obs.getNormalizedModel())))
              .toList();
      case COMPARABLE_VARIANT -> {
        if (targetMount != null) {
          yield candidates.stream()
              .filter(
                  obs ->
                      targetBrand.equals(normalizeUpper(obs.getBrand()))
                          && targetMount.equals(normalizeUpper(obs.getLensMount())))
              .toList();
        }
        yield candidates.stream()
            .filter(obs -> targetBrand.equals(normalizeUpper(obs.getBrand())))
            .toList();
      }
      case FALLBACK_CATEGORY -> candidates;
      case NONE -> List.of();
    };
  }

  private final class CandidateCache {
    private final ConsignmentItem item;
    private List<MarketPriceObservation> soldEligible;
    private List<MarketPriceObservation> soldWithReview;
    private List<MarketPriceObservation> askEligible;
    private List<MarketPriceObservation> askWithReview;

    private CandidateCache(ConsignmentItem item) {
      this.item = item;
    }

    private List<MarketPriceObservation> soldEligible() {
      if (soldEligible == null) {
        soldEligible = query(PriceSpaceType.SOLD_TRANSACTION, ELIGIBLE_ONLY);
      }
      return soldEligible;
    }

    private List<MarketPriceObservation> soldWithReview() {
      if (soldWithReview == null) {
        soldWithReview = query(PriceSpaceType.SOLD_TRANSACTION, ELIGIBLE_AND_REVIEW);
      }
      return soldWithReview;
    }

    private List<MarketPriceObservation> askEligible() {
      if (askEligible == null) {
        askEligible = query(PriceSpaceType.ASKING_LISTING, ELIGIBLE_ONLY);
      }
      return askEligible;
    }

    private List<MarketPriceObservation> askWithReview() {
      if (askWithReview == null) {
        askWithReview = query(PriceSpaceType.ASKING_LISTING, ELIGIBLE_AND_REVIEW);
      }
      return askWithReview;
    }

    private List<MarketPriceObservation> query(
        PriceSpaceType priceSpace, List<ObservationEligibility> eligibilities) {
      return observationRepository
          .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
              item.getItemType(), priceSpace, eligibilities, item.isComboBundle());
    }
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
}
