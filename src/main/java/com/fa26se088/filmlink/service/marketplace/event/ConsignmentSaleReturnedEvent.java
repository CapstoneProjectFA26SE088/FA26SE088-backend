package com.fa26se088.filmlink.service.marketplace.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Sự kiện yêu cầu trả hàng ký gửi trong hạn 7 ngày đã được chấp nhận (UC66, BR-56).
 *
 * <p>Phát trong transaction khi yêu cầu trả hàng chuyển sang {@code ACCEPTED} (dù do Film Lab chấp
 * nhận trực tiếp hay do Admin phân xử). Listener hậu-commit ({@code
 * MarketObservationEventListener}) lắng nghe để hạ {@code eligibility = EXCLUDED} cho bản ghi quan
 * sát {@code INTERNAL_SALE} tương ứng, đảm bảo giao dịch bị trả hàng không làm nhiễu tập {@code
 * P_m_SOLD}.
 *
 * @param saleId id giao dịch ký gửi bị trả hàng
 * @param returnRequestId id yêu cầu trả hàng đã được chấp nhận
 * @param returnedAt thời điểm chấp nhận trả hàng
 */
public record ConsignmentSaleReturnedEvent(
    Long saleId, Long returnRequestId, Instant returnedAt) {

  public ConsignmentSaleReturnedEvent {
    Objects.requireNonNull(saleId, "saleId");
    Objects.requireNonNull(returnRequestId, "returnRequestId");
    Objects.requireNonNull(returnedAt, "returnedAt");
  }
}
