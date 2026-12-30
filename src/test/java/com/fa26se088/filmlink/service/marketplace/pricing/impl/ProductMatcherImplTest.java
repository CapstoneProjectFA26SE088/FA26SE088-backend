package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.repository.marketplace.pricing.MarketPriceObservationRepository;
import com.fa26se088.filmlink.service.marketplace.pricing.ProductMatcher.ProductMatchResult;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Kiểm thử đơn vị Layer 2 (V4 Algo 1): khớp 3 tầng và tách biệt tuyệt đối SOLD / ASKING. */
@ExtendWith(MockitoExtension.class)
class ProductMatcherImplTest {

  private static final List<ObservationEligibility> ELIGIBLE_ONLY =
      List.of(ObservationEligibility.ELIGIBLE);
  private static final List<ObservationEligibility> ELIGIBLE_AND_REVIEW =
      List.of(ObservationEligibility.ELIGIBLE, ObservationEligibility.NEEDS_REVIEW);

  @Mock private MarketPriceObservationRepository observationRepository;

  private ProductMatcherImpl matcher;

  @BeforeEach
  void setUp() {
    matcher = new ProductMatcherImpl(observationRepository, new AssetIdentityNormalizerImpl());
  }

  @Test
  @DisplayName("TC-RPE-L2-01 SOLD_TRANSACTION ELIGIBLE >= 3 wins and never mixes ASKING_LISTING")
  void tcRpeL201_soldEligibleSufficient_neverMixesAsking() {
    ConsignmentItem item = cameraItem("Canon", "AE-1 Program", "AE1PROGRAM", "FD");
    List<MarketPriceObservation> sold =
        List.of(
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_600_000L),
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_800_000L),
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 4_000_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(sold);

    ProductMatchResult result = matcher.match(item);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.SOLD_TRANSACTION);
    assertThat(result.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(result.observations()).hasSize(3);
    assertThat(result.askingPriceOnly()).isFalse();
    assertThat(result.needsReviewFallbackUsed()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-L2-02 SOLD ELIGIBLE < 3 supplements SOLD NEEDS_REVIEW before falling back to ASKING")
  void tcRpeL202_soldSupplementsNeedsReview_flagsPr10WithoutAsking() {
    ConsignmentItem item = cameraItem("Canon", "AE-1 Program", "AE1PROGRAM", "FD");
    List<MarketPriceObservation> soldEligible =
        List.of(
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_600_000L),
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_800_000L));
    List<MarketPriceObservation> soldWithReview =
        List.of(
            soldEligible.get(0),
            soldEligible.get(1),
            obs("CANON", "AE1PROGRAM", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.NEEDS_REVIEW, 3_700_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(soldEligible);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(soldWithReview);

    ProductMatchResult result = matcher.match(item);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.SOLD_TRANSACTION);
    assertThat(result.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(result.observations()).hasSize(3);
    assertThat(result.askingPriceOnly()).isFalse();
    assertThat(result.needsReviewFallbackUsed()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-L2-03 Cold-start falls back to ASKING_LISTING ELIGIBLE when SOLD < 3")
  void tcRpeL203_coldStart_fallsBackToAskingEligible() {
    ConsignmentItem item = cameraItem("Nikon", "FM2n", "FM2N", "F");
    List<MarketPriceObservation> askEligible =
        List.of(
            obs("NIKON", "FM2N", "F", PriceSpaceType.ASKING_LISTING, ObservationEligibility.ELIGIBLE, 6_500_000L),
            obs("NIKON", "FM2N", "F", PriceSpaceType.ASKING_LISTING, ObservationEligibility.ELIGIBLE, 7_000_000L),
            obs("NIKON", "FM2N", "F", PriceSpaceType.ASKING_LISTING, ObservationEligibility.ELIGIBLE, 7_200_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(askEligible);

    ProductMatchResult result = matcher.match(item);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.ASKING_LISTING);
    assertThat(result.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(result.askingPriceOnly()).isTrue();
    assertThat(result.needsReviewFallbackUsed()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-L2-04 Cold-start ASKING with NEEDS_REVIEW flags both PR-07 and PR-10")
  void tcRpeL204_coldStartAskingNeedsReview_flagsAskingAndNeedsReview() {
    ConsignmentItem item = cameraItem("Pentax", "K1000", "K1000", "PK");
    List<MarketPriceObservation> askReview =
        List.of(
            obs("PENTAX", "K1000", "PK", PriceSpaceType.ASKING_LISTING, ObservationEligibility.NEEDS_REVIEW, 2_800_000L),
            obs("PENTAX", "K1000", "PK", PriceSpaceType.ASKING_LISTING, ObservationEligibility.NEEDS_REVIEW, 3_000_000L),
            obs("PENTAX", "K1000", "PK", PriceSpaceType.ASKING_LISTING, ObservationEligibility.NEEDS_REVIEW, 3_200_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(askReview);

    ProductMatchResult result = matcher.match(item);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.ASKING_LISTING);
    assertThat(result.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(result.askingPriceOnly()).isTrue();
    assertThat(result.needsReviewFallbackUsed()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-L2-05 3-tier hierarchy degrades EXACT -> COMPARABLE_VARIANT -> FALLBACK_CATEGORY -> NONE")
  void tcRpeL205_threeTierFallback_resolvesComparableFallbackAndNone() {
    ConsignmentItem item = cameraItem("Canon", "F-1 New", "F1NEW", "FD");

    // Comparable variant: same brand + mount FD, different model
    List<MarketPriceObservation> comparablePool =
        List.of(
            obs("CANON", "A1", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 4_000_000L),
            obs("CANON", "AE1", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_500_000L),
            obs("CANON", "FTB", "FD", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 2_800_000L));
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                anyBoolean()))
        .thenReturn(comparablePool);

    ProductMatchResult comparable = matcher.match(item);
    assertThat(comparable.matchLevel()).isEqualTo(MatchLevel.COMPARABLE_VARIANT);
    assertThat(comparable.observations()).hasSize(3);

    // Fallback category: different brand/mount
    List<MarketPriceObservation> categoryPool =
        List.of(
            obs("NIKON", "FM2", "F", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 6_000_000L),
            obs("OLYMPUS", "OM1", "OM", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 4_200_000L),
            obs("PENTAX", "MX", "PK", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 3_900_000L));
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                anyBoolean()))
        .thenReturn(categoryPool);

    ProductMatchResult fallback = matcher.match(item);
    assertThat(fallback.matchLevel()).isEqualTo(MatchLevel.FALLBACK_CATEGORY);
    assertThat(fallback.observations()).hasSize(3);

    // Empty database -> NONE
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                anyBoolean()))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                anyBoolean()))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                anyBoolean()))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_AND_REVIEW),
                anyBoolean()))
        .thenReturn(List.of());

    ProductMatchResult none = matcher.match(item);
    assertThat(none.matchLevel()).isEqualTo(MatchLevel.NONE);
    assertThat(none.observations()).isEmpty();
    assertThat(none.askingPriceOnly()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-L2-06 Sparse SOLD_TRANSACTION (2 samples) beats smaller ASKING pool without mixing")
  void tcRpeL206_sparseSoldBeatsEmptyAsking_preservesSoldSpace() {
    ConsignmentItem item = cameraItem("Leica", "M6", "M6", "M");
    List<MarketPriceObservation> twoSold =
        List.of(
            obs("LEICA", "M6", "M", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 55_000_000L),
            obs("LEICA", "M6", "M", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 58_000_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(twoSold);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(twoSold);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(
            List.of(
                obs("LEICA", "M6", "M", PriceSpaceType.ASKING_LISTING, ObservationEligibility.ELIGIBLE, 65_000_000L)));

    ProductMatchResult result = matcher.match(item);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.SOLD_TRANSACTION);
    assertThat(result.observations()).hasSize(2);
    assertThat(result.askingPriceOnly()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-PA-L2-01 Phase A V4 Benchmark: Layer 2 price-space separation and cold-start NEEDS_REVIEW telemetry")
  void tcRpePaL201_phaseAV4Benchmark_printsLayer2MatchTelemetry() {
    ConsignmentItem item = cameraItem("Minolta", "SRT 101", "SRT101", "SR");
    List<MarketPriceObservation> askNeedsReview =
        List.of(
            obs("MINOLTA", "SRT101", "SR", PriceSpaceType.ASKING_LISTING, ObservationEligibility.NEEDS_REVIEW, 1_100_000L),
            obs("MINOLTA", "SRT101", "SR", PriceSpaceType.ASKING_LISTING, ObservationEligibility.NEEDS_REVIEW, 1_200_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(List.of());
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(askNeedsReview);

    ProductMatchResult coldStart = matcher.match(item);
    System.out.printf(
        "[AUDIT-L2] Minolta SRT 101 coldStart -> priceSpace=%s, matchLevel=%s, count=%d, askingOnly=%s, needsReviewFallback=%s%n",
        coldStart.priceSpaceUsed(),
        coldStart.matchLevel(),
        coldStart.observations().size(),
        coldStart.askingPriceOnly(),
        coldStart.needsReviewFallbackUsed());

    assertThat(coldStart.priceSpaceUsed()).isEqualTo(PriceSpaceType.ASKING_LISTING);
    assertThat(coldStart.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(coldStart.observations()).hasSize(2);
    assertThat(coldStart.askingPriceOnly()).isTrue();
    assertThat(coldStart.needsReviewFallbackUsed()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-L2-07 EXACT_MODEL ASKING (n=1) beats unrelated FALLBACK_CATEGORY SOLD (n=2+)")
  void tcRpeL207_exactModelAskingBeatsUnrelatedFallbackSold() {
    ConsignmentItem olympusOm1 = cameraItem("Olympus", "OM-1", "OM1", null);
    List<MarketPriceObservation> unrelatedSold =
        List.of(
            obs("LEICA", "M6CLASSIC072CHROME", "M", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 48_000_000L),
            obs("CONTAX", "T2TITANIUMSILVER", null, PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 24_000_000L),
            obs("HASSELBLAD", "500CM", "V", PriceSpaceType.SOLD_TRANSACTION, ObservationEligibility.ELIGIBLE, 55_000_000L));
    List<MarketPriceObservation> exactAsk =
        List.of(
            obs("OLYMPUS", "OM1", null, PriceSpaceType.ASKING_LISTING, ObservationEligibility.ELIGIBLE, 700_000L));

    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(unrelatedSold);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.SOLD_TRANSACTION),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(unrelatedSold);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_ONLY),
                eq(false)))
        .thenReturn(exactAsk);
    when(observationRepository
            .findByAssetTypeAndPriceSpaceAndEligibilityInAndNoiseFalseAndComboBundleOrderByObservedAtDesc(
                eq(ConsignmentItemType.CAMERA_BODY),
                eq(PriceSpaceType.ASKING_LISTING),
                eq(ELIGIBLE_AND_REVIEW),
                eq(false)))
        .thenReturn(exactAsk);

    ProductMatchResult result = matcher.match(olympusOm1);

    assertThat(result.priceSpaceUsed()).isEqualTo(PriceSpaceType.ASKING_LISTING);
    assertThat(result.matchLevel()).isEqualTo(MatchLevel.EXACT_MODEL);
    assertThat(result.observations()).hasSize(1);
    assertThat(result.observations().getFirst().getObservedPriceVnd()).isEqualTo(700_000L);
    assertThat(result.askingPriceOnly()).isTrue();
    assertThat(result.needsReviewFallbackUsed()).isFalse();
  }

  private static ConsignmentItem cameraItem(
      String brand, String modelName, String normalizedModel, String lensMount) {
    ConsignmentItem item = new ConsignmentItem();
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName(brand + " " + modelName);
    item.setBrand(brand);
    item.setModelName(modelName);
    item.setNormalizedModel(normalizedModel);
    item.setLensMount(lensMount);
    item.setComboBundle(false);
    return item;
  }

  private static MarketPriceObservation obs(
      String brand,
      String normalizedModel,
      String mount,
      PriceSpaceType space,
      ObservationEligibility eligibility,
      long priceVnd) {
    MarketPriceObservation o = new MarketPriceObservation();
    o.setAssetType(ConsignmentItemType.CAMERA_BODY);
    o.setBrand(brand);
    o.setNormalizedModel(normalizedModel);
    o.setLensMount(mount);
    o.setPriceSpace(space);
    o.setEligibility(eligibility);
    o.setObservedPriceVnd(priceVnd);
    o.setNoise(false);
    o.setComboBundle(false);
    return o;
  }
}
