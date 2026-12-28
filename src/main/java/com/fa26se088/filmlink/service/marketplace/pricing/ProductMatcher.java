package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.pricing.MarketPriceObservation;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.MatchLevel;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import java.util.List;

/**
 * Layer 2 (V4 Algo 1): Bộ khớp sản phẩm 3 tầng ({@code EXACT_MODEL} -> {@code COMPARABLE_VARIANT}
 * -> {@code FALLBACK_CATEGORY}) với tách biệt nghiêm ngặt không gian giá {@code SOLD_TRANSACTION}
 * và {@code ASKING_LISTING}.
 */
public interface ProductMatcher {

  /** Kết quả chọn tập quan sát thị trường cho một thiết bị ký gửi. */
  record ProductMatchResult(
      PriceSpaceType priceSpaceUsed,
      MatchLevel matchLevel,
      List<MarketPriceObservation> observations,
      boolean askingPriceOnly,
      boolean needsReviewFallbackUsed) {}

  /** Tìm tập quan sát thị trường phù hợp nhất cho thiết bị ký gửi theo thứ tự ưu tiên V4. */
  ProductMatchResult match(ConsignmentItem item);
}
