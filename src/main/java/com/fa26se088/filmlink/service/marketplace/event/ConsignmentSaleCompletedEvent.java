package com.fa26se088.filmlink.service.marketplace.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Sự kiện giao dịch mua bán ký gửi đã hoàn tất bàn giao tại Lab (UC63, UC64).
 *
 * <p>Phát trong transaction bàn giao khi {@code ConsignmentSale} chuyển sang {@code COMPLETED}.
 * Listener hậu-commit ({@code MarketObservationEventListener}) lắng nghe để nạp bản ghi {@code
 * SOLD_TRANSACTION / INTERNAL_SALE} vào {@code market_price_observations} (Internal Data Flywheel)
 * theo đúng giá bán thực tế ({@code item_price_vnd}).
 *
 * @param saleId id giao dịch ký gửi đã hoàn tất
 * @param consignmentItemId id thiết bị ký gửi đã bán
 * @param soldPriceVnd giá bán thực tế của thiết bị (VND, tuyệt đối không dùng suggested_price)
 * @param completedAt thời điểm hoàn tất bàn giao
 */
public record ConsignmentSaleCompletedEvent(
    Long saleId, Long consignmentItemId, Long soldPriceVnd, Instant completedAt) {

  public ConsignmentSaleCompletedEvent {
    Objects.requireNonNull(saleId, "saleId");
    Objects.requireNonNull(consignmentItemId, "consignmentItemId");
    Objects.requireNonNull(soldPriceVnd, "soldPriceVnd");
    Objects.requireNonNull(completedAt, "completedAt");
  }
}
