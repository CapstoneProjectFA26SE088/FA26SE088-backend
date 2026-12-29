package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.config.ReferencePriceProperties;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.service.marketplace.pricing.PreIqrDeduplicator.DeduplicationResult;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Kiểm thử đơn vị Layer 3A (V4 Algo 2): khử trùng lặp cửa sổ trượt 30 ngày &amp; phát hiện spam PR-08. */
class PreIqrDeduplicatorImplTest {

  private static final Instant T0 = Instant.parse("2026-12-29T00:00:00Z");

  private final PreIqrDeduplicatorImpl deduplicator = new PreIqrDeduplicatorImpl();
  private final ReferencePriceConfig config = defaultConfig();

  @Test
  @DisplayName("TC-RPE-A2-01 SOLD_TRANSACTION observations are NEVER deduplicated")
  void tcRpeA201_soldTransactions_neverDeduplicated() {
    List<MarketPriceObservation> sold =
        List.of(
            obs(1L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "seller-1", T0),
            obs(2L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "seller-1", T0.minus(Duration.ofHours(2))),
            obs(3L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "seller-1", T0.minus(Duration.ofDays(1))),
            obs(4L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "seller-1", T0.minus(Duration.ofDays(2))));

    DeduplicationResult result =
        deduplicator.deduplicate(sold, PriceSpaceType.SOLD_TRANSACTION, config);

    assertThat(result.rawCount()).isEqualTo(4);
    assertThat(result.uniqueCount()).isEqualTo(4);
    assertThat(result.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.0000"));
    assertThat(result.maxSameSellerDuplicates()).isZero();
    assertThat(result.flagPr08Spam()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-A2-02 Chợ Tốt spam cluster collapses duplicates, keeps newest, flags PR-08 (> 0.50)")
  void tcRpeA202_choTotSpamCluster_collapsesToNewestAndFlagsPr08() {
    // 5 reposts of identical Canon AE-1 Program in Quận 1 at 3.5M + 2 distinct genuine listings
    List<MarketPriceObservation> raw =
        List.of(
            obs(10L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spammer-A", T0.minus(Duration.ofDays(20))),
            obs(11L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spammer-A", T0.minus(Duration.ofDays(10))),
            obs(12L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spammer-A", T0.minus(Duration.ofDays(5))),
            obs(13L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spammer-A", T0.minus(Duration.ofDays(2))),
            obs(14L, "CANON", "AE1PROGRAM", "Quận 1", 3_500_000L, "spammer-A", T0), // newest kept
            obs(15L, "CANON", "AE1PROGRAM", "Quận 3", 3_200_000L, "user-B", T0.minus(Duration.ofDays(3))),
            obs(16L, "CANON", "AE1PROGRAM", "Bình Thạnh", 4_100_000L, "user-C", T0.minus(Duration.ofDays(1))));

    DeduplicationResult result =
        deduplicator.deduplicate(raw, PriceSpaceType.ASKING_LISTING, config);

    assertThat(result.rawCount()).isEqualTo(7);
    assertThat(result.uniqueCount()).isEqualTo(3);
    // 1 - 3/7 = 4/7 = 0.5714 > 0.50
    assertThat(result.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.5714"));
    assertThat(result.maxSameSellerDuplicates()).isEqualTo(4);
    assertThat(result.flagPr08Spam()).isTrue();
    // Kept listing for the 3.5M Quận 1 cluster must be the newest (id=14, observedAt=T0)
    assertThat(result.uniqueObservations())
        .extracting(MarketPriceObservation::getId)
        .containsExactlyInAnyOrder(14L, 15L, 16L);
  }

  @Test
  @DisplayName("TC-RPE-A2-03 Exact W_dedup = 30d boundary: <= 30d collapses, 30d + 1s stays distinct")
  void tcRpeA203_rollingWindowBoundary30Days_exactCutoff() {
    List<MarketPriceObservation> withinExact30d =
        List.of(
            obs(1L, "NIKON", "FM2N", "Quận 1", 6_500_000L, "s1", T0),
            obs(2L, "NIKON", "FM2N", "Quận 1", 6_500_000L, "s1", T0.minus(Duration.ofDays(30))));

    DeduplicationResult collapsed =
        deduplicator.deduplicate(withinExact30d, PriceSpaceType.ASKING_LISTING, config);
    assertThat(collapsed.uniqueCount()).isEqualTo(1);
    assertThat(collapsed.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.5000"));
    // Exactly 0.5000 is NOT strictly greater than tau_dup (0.50) and seller dup count is 1 < 3
    assertThat(collapsed.flagPr08Spam()).isFalse();

    List<MarketPriceObservation> beyond30d =
        List.of(
            obs(1L, "NIKON", "FM2N", "Quận 1", 6_500_000L, "s1", T0),
            obs(
                2L,
                "NIKON",
                "FM2N",
                "Quận 1",
                6_500_000L,
                "s1",
                T0.minus(Duration.ofDays(30)).minusSeconds(1)));

    DeduplicationResult keptBoth =
        deduplicator.deduplicate(beyond30d, PriceSpaceType.ASKING_LISTING, config);
    assertThat(keptBoth.uniqueCount()).isEqualTo(2);
    assertThat(keptBoth.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.0000"));
    assertThat(keptBoth.flagPr08Spam()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-A2-04 Same-seller >= 3 duplicates triggers PR-08 even when duplicateRatio <= 0.50")
  void tcRpeA204_sameSellerThreeDuplicates_triggersPr08DespiteLowOverallRatio() {
    // 4 identical posts from spammer-X (1 kept + 3 dupes) + 6 distinct posts -> 10 raw, 7 unique, ratio = 0.3000 <= 0.50
    List<MarketPriceObservation> raw =
        List.of(
            obs(1L, "CANON", "AE1", "Quận 1", 3_000_000L, "spammer-X", T0),
            obs(2L, "CANON", "AE1", "Quận 1", 3_000_000L, "spammer-X", T0.minus(Duration.ofDays(1))),
            obs(3L, "CANON", "AE1", "Quận 1", 3_000_000L, "spammer-X", T0.minus(Duration.ofDays(2))),
            obs(4L, "CANON", "AE1", "Quận 1", 3_000_000L, "spammer-X", T0.minus(Duration.ofDays(3))),
            obs(5L, "CANON", "AE1", "Quận 2", 3_100_000L, "u1", T0),
            obs(6L, "CANON", "AE1", "Quận 3", 3_200_000L, "u2", T0),
            obs(7L, "CANON", "AE1", "Quận 4", 3_300_000L, "u3", T0),
            obs(8L, "CANON", "AE1", "Quận 5", 3_400_000L, "u4", T0),
            obs(9L, "CANON", "AE1", "Quận 7", 3_500_000L, "u5", T0),
            obs(10L, "CANON", "AE1", "Phú Nhuận", 3_600_000L, "u6", T0));

    DeduplicationResult result =
        deduplicator.deduplicate(raw, PriceSpaceType.ASKING_LISTING, config);

    assertThat(result.rawCount()).isEqualTo(10);
    assertThat(result.uniqueCount()).isEqualTo(7);
    assertThat(result.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.3000"));
    assertThat(result.maxSameSellerDuplicates()).isEqualTo(3);
    assertThat(result.flagPr08Spam()).isTrue();
  }

  @Test
  @DisplayName("TC-RPE-A2-05 Different districts or prices are never collapsed")
  void tcRpeA205_differentDistrictOrPrice_keptDistinct() {
    List<MarketPriceObservation> raw =
        List.of(
            obs(1L, "OLYMPUS", "OM1", "Quận 1", 4_000_000L, "s1", T0),
            obs(2L, "OLYMPUS", "OM1", "Quận 3", 4_000_000L, "s1", T0),
            obs(3L, "OLYMPUS", "OM1", "Quận 1", 4_100_000L, "s1", T0));

    DeduplicationResult result =
        deduplicator.deduplicate(raw, PriceSpaceType.ASKING_LISTING, config);

    assertThat(result.uniqueCount()).isEqualTo(3);
    assertThat(result.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.0000"));
    assertThat(result.flagPr08Spam()).isFalse();
  }

  @Test
  @DisplayName("TC-RPE-PA-A2-01 Phase A V4 Benchmark: Canon EOS Rebel G spam, normal reposts, 31d window, and SOLD protection")
  void tcRpePaA201_phaseAV4Benchmark_printsAndAssertsExactDedupMetrics() {
    // 1. Canon EOS Rebel G spam cluster: 4 duplicate ASKING_LISTING rows in Gò Vấp at 150,000 VND within 30d
    List<MarketPriceObservation> rebelSpam =
        List.of(
            obs(101L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "rebel-seller", T0.minus(Duration.ofDays(25))),
            obs(102L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "rebel-seller", T0.minus(Duration.ofDays(12))),
            obs(103L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "rebel-seller", T0.minus(Duration.ofDays(4))),
            obs(104L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "rebel-seller", T0));
    DeduplicationResult rebelRes =
        deduplicator.deduplicate(rebelSpam, PriceSpaceType.ASKING_LISTING, config);
    System.out.printf(
        "[AUDIT-A2] rebelSpam -> raw=%d, unique=%d, keptIds=%s, dupRatio=%s, maxSellerDup=%d, flagPr08=%s%n",
        rebelRes.rawCount(),
        rebelRes.uniqueCount(),
        rebelRes.uniqueObservations().stream().map(MarketPriceObservation::getId).toList(),
        rebelRes.duplicateRatio(),
        rebelRes.maxSameSellerDuplicates(),
        rebelRes.flagPr08Spam());
    assertThat(rebelRes.rawCount()).isEqualTo(4);
    assertThat(rebelRes.uniqueCount()).isEqualTo(1);
    assertThat(rebelRes.uniqueObservations().get(0).getId()).isEqualTo(104L);
    assertThat(rebelRes.uniqueObservations().get(0).getObservedAt()).isEqualTo(T0);
    assertThat(rebelRes.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.7500"));
    assertThat(rebelRes.flagPr08Spam()).isTrue();

    // 2. Normal reposts (decoupled alerting): 10 listings with 2 reposts -> 8 unique, ratio = 0.2000, flagPr08 = false
    List<MarketPriceObservation> normalReposts =
        List.of(
            obs(201L, "Minolta", "SRT101", "Quận 1", 1_100_000L, "s1", T0),
            obs(202L, "Minolta", "SRT101", "Quận 1", 1_100_000L, "s1", T0.minus(Duration.ofDays(5))),
            obs(203L, "Minolta", "SRT101", "Quận 3", 1_200_000L, "s2", T0),
            obs(204L, "Minolta", "SRT101", "Quận 3", 1_200_000L, "s2", T0.minus(Duration.ofDays(7))),
            obs(205L, "Minolta", "SRT101", "Bình Thạnh", 1_150_000L, "s3", T0),
            obs(206L, "Minolta", "SRT101", "Phú Nhuận", 1_250_000L, "s4", T0),
            obs(207L, "Minolta", "SRT101", "Tân Bình", 1_300_000L, "s5", T0),
            obs(208L, "Minolta", "SRT101", "Quận 7", 1_180_000L, "s6", T0),
            obs(209L, "Minolta", "SRT101", "Thủ Đức", 1_220_000L, "s7", T0),
            obs(210L, "Minolta", "SRT101", "Quận 10", 1_190_000L, "s8", T0));
    DeduplicationResult normalRes =
        deduplicator.deduplicate(normalReposts, PriceSpaceType.ASKING_LISTING, config);
    System.out.printf(
        "[AUDIT-A2] normalReposts -> raw=%d, unique=%d, dupRatio=%s, maxSellerDup=%d, flagPr08=%s%n",
        normalRes.rawCount(),
        normalRes.uniqueCount(),
        normalRes.duplicateRatio(),
        normalRes.maxSameSellerDuplicates(),
        normalRes.flagPr08Spam());
    assertThat(normalRes.rawCount()).isEqualTo(10);
    assertThat(normalRes.uniqueCount()).isEqualTo(8);
    assertThat(normalRes.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.2000"));
    assertThat(normalRes.flagPr08Spam()).isFalse();

    // 3. 31 days apart: NOT deduplicated
    List<MarketPriceObservation> gap31Days =
        List.of(
            obs(301L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "s1", T0),
            obs(302L, "Canon", "EOSREBELG", "Gò Vấp", 150_000L, "s1", T0.minus(Duration.ofDays(31))));
    DeduplicationResult gapRes =
        deduplicator.deduplicate(gap31Days, PriceSpaceType.ASKING_LISTING, config);
    System.out.printf(
        "[AUDIT-A2] gap31Days -> raw=%d, unique=%d, dupRatio=%s, flagPr08=%s%n",
        gapRes.rawCount(), gapRes.uniqueCount(), gapRes.duplicateRatio(), gapRes.flagPr08Spam());
    assertThat(gapRes.uniqueCount()).isEqualTo(2);
    assertThat(gapRes.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.0000"));
    assertThat(gapRes.flagPr08Spam()).isFalse();

    // 4. Distinct SOLD_TRANSACTION rows with distinct consignmentSaleId at same price & district: NEVER deduplicated
    MarketPriceObservation s1 = obs(401L, "Canon", "AE1PROGRAM", "Gò Vấp", 3_500_000L, "lab-1", T0);
    s1.setConsignmentSaleId(9001L);
    MarketPriceObservation s2 =
        obs(402L, "Canon", "AE1PROGRAM", "Gò Vấp", 3_500_000L, "lab-1", T0.minus(Duration.ofDays(2)));
    s2.setConsignmentSaleId(9002L);
    MarketPriceObservation s3 =
        obs(403L, "Canon", "AE1PROGRAM", "Gò Vấp", 3_500_000L, "lab-1", T0.minus(Duration.ofDays(5)));
    s3.setConsignmentSaleId(9003L);
    DeduplicationResult soldRes =
        deduplicator.deduplicate(List.of(s1, s2, s3), PriceSpaceType.SOLD_TRANSACTION, config);
    System.out.printf(
        "[AUDIT-A2] soldDistinctSales -> raw=%d, unique=%d, dupRatio=%s, flagPr08=%s%n",
        soldRes.rawCount(), soldRes.uniqueCount(), soldRes.duplicateRatio(), soldRes.flagPr08Spam());
    assertThat(soldRes.uniqueCount()).isEqualTo(3);
    assertThat(soldRes.duplicateRatio()).isEqualByComparingTo(new BigDecimal("0.0000"));
    assertThat(soldRes.flagPr08Spam()).isFalse();
  }

  private static MarketPriceObservation obs(
      Long id,
      String brand,
      String model,
      String district,
      long priceVnd,
      String sellerHash,
      Instant observedAt) {
    MarketPriceObservation o = new MarketPriceObservation();
    ReflectionTestUtils.setField(o, "id", id);
    o.setBrand(brand);
    o.setNormalizedModel(model);
    o.setDistrict(district);
    o.setObservedPriceVnd(priceVnd);
    o.setSellerHash(sellerHash);
    o.setObservedAt(observedAt);
    return o;
  }

  private static ReferencePriceConfig defaultConfig() {
    ReferencePriceProperties p = new ReferencePriceProperties();
    return new ReferencePriceConfig(
        p.getEngineVersion(),
        p.getConfWeightSample(),
        p.getConfWeightMatch(),
        p.getConfWeightCondition(),
        p.getConfWeightRecency(),
        p.getConfNTarget(),
        p.getConfHalfLifeDays(),
        p.getConfGammaAsk(),
        p.getConfTierMediumMin(),
        p.getConfTierHighMin(),
        p.getDedupWindowDays(),
        p.getDedupSpamRatioThreshold(),
        p.getTukeyKSoft(),
        p.getTukeyKExtreme(),
        p.getDispersionHighThreshold(),
        p.getQuantileMethod(),
        p.getGradeFactorA(),
        p.getGradeFactorB(),
        p.getGradeFactorC(),
        p.getGradeFactorD(),
        p.getFuncFactorWorking(),
        p.getFuncFactorMinorIssue(),
        p.getFuncFactorPartsOrRepair(),
        p.getOpticalClaOffsetVnd(),
        p.getStaleObservationDays());
  }
}
