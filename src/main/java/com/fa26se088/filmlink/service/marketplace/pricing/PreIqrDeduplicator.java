package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.math.BigDecimal;
import java.util.List;

/**
 * Layer 3A (V4 Algo 2): Chống trùng lặp âm thầm trước khi tính IQR (ngăn sụp đổ {@code IQR = 0})
 * và tách biệt cờ cảnh báo spam {@code PR-08} gửi Admin.
 */
public interface PreIqrDeduplicator {

  /** Kết quả khử trùng lặp trước IQR. */
  record DeduplicationResult(
      int rawCount,
      int uniqueCount,
      BigDecimal duplicateRatio,
      int maxSameSellerDuplicates,
      boolean flagPr08Spam,
      List<MarketPriceObservation> uniqueObservations) {}

  /**
   * Khử trùng lặp danh sách quan sát trước khi tính phân vị/IQR.
   *
   * <p>Tuyệt đối không gộp các giao dịch {@code SOLD_TRANSACTION} có {@code consignmentSaleId} hoặc
   * {@code externalRef} khác nhau.
   */
  DeduplicationResult deduplicate(
      List<MarketPriceObservation> rawObservations,
      PriceSpaceType priceSpace,
      ReferencePriceConfig config);
}
