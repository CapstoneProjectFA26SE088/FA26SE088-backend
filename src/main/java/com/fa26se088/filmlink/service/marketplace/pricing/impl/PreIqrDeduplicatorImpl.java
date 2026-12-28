package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.service.marketplace.pricing.PreIqrDeduplicator;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 3A (V4 Algo 2): khử trùng lặp trong cửa sổ trượt {@code W_dedup} ngày theo khóa
 * {@code (brand, normalizedModel, district, observedPriceVnd)} cho {@code ASKING_LISTING}, giữ lại
 * bản ghi mới nhất, và tách riêng ngưỡng cảnh báo spam {@code PR-08}.
 */
@Component
public class PreIqrDeduplicatorImpl implements PreIqrDeduplicator {

  private static final int SAME_SELLER_SPAM_THRESHOLD = 3;
  private static final int RATIO_SCALE = 4;

  @Override
  public DeduplicationResult deduplicate(
      List<MarketPriceObservation> rawObservations,
      PriceSpaceType priceSpace,
      ReferencePriceConfig config) {
    if (rawObservations == null || rawObservations.isEmpty()) {
      return new DeduplicationResult(0, 0, BigDecimal.ZERO.setScale(RATIO_SCALE), 0, false, List.of());
    }

    int rawCount = rawObservations.size();

    // Không bao giờ gộp các giao dịch SOLD_TRANSACTION độc lập
    if (priceSpace == PriceSpaceType.SOLD_TRANSACTION) {
      return new DeduplicationResult(
          rawCount,
          rawCount,
          BigDecimal.ZERO.setScale(RATIO_SCALE),
          0,
          false,
          List.copyOf(rawObservations));
    }

    List<MarketPriceObservation> sortedDesc =
        rawObservations.stream()
            .sorted(
                Comparator.comparing(
                        MarketPriceObservation::getObservedAt,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(
                        MarketPriceObservation::getId,
                        Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();

    Duration window = Duration.ofDays(config.dedupWindowDays());
    Map<DedupKey, List<Instant>> keptTimestampsByKey = new HashMap<>();
    Map<String, Integer> duplicateCountBySeller = new HashMap<>();
    List<MarketPriceObservation> unique = new ArrayList<>();

    for (MarketPriceObservation obs : sortedDesc) {
      DedupKey key =
          new DedupKey(
              normUpper(obs.getBrand()),
              normUpper(obs.getNormalizedModel()),
              normLower(obs.getDistrict()),
              obs.getObservedPriceVnd());
      List<Instant> keptTimes = keptTimestampsByKey.computeIfAbsent(key, k -> new ArrayList<>());
      if (isDuplicateWithinWindow(obs.getObservedAt(), keptTimes, window)) {
        if (obs.getSellerHash() != null && !obs.getSellerHash().isBlank()) {
          duplicateCountBySeller.merge(obs.getSellerHash(), 1, Integer::sum);
        }
      } else {
        keptTimes.add(obs.getObservedAt());
        unique.add(obs);
      }
    }

    int uniqueCount = unique.size();
    BigDecimal uniqueRatio =
        BigDecimal.valueOf(uniqueCount)
            .divide(BigDecimal.valueOf(rawCount), RATIO_SCALE + 2, RoundingMode.HALF_UP);
    BigDecimal duplicateRatio =
        BigDecimal.ONE.subtract(uniqueRatio).setScale(RATIO_SCALE, RoundingMode.HALF_UP);

    int maxSameSellerDuplicates =
        duplicateCountBySeller.values().stream().mapToInt(Integer::intValue).max().orElse(0);

    boolean flagPr08Spam =
        duplicateRatio.compareTo(config.dedupSpamRatioThreshold()) > 0
            || maxSameSellerDuplicates >= SAME_SELLER_SPAM_THRESHOLD;

    return new DeduplicationResult(
        rawCount, uniqueCount, duplicateRatio, maxSameSellerDuplicates, flagPr08Spam, unique);
  }

  private boolean isDuplicateWithinWindow(
      Instant observedAt, List<Instant> keptTimestamps, Duration window) {
    if (keptTimestamps.isEmpty()) {
      return false;
    }
    if (observedAt == null) {
      return true;
    }
    for (Instant kept : keptTimestamps) {
      if (kept == null) {
        return true;
      }
      Duration diff = Duration.between(observedAt, kept).abs();
      if (diff.compareTo(window) <= 0) {
        return true;
      }
    }
    return false;
  }

  private String normUpper(String s) {
    return s == null ? "" : s.strip().toUpperCase(Locale.ROOT);
  }

  private String normLower(String s) {
    return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
  }

  private record DedupKey(
      String brand, String normalizedModel, String district, Long observedPriceVnd) {}
}
