package com.fa26se088.filmlink.service.marketplace.pricing.listener;

import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleCompletedEvent;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleReturnedEvent;
import com.fa26se088.filmlink.service.marketplace.pricing.MarketObservationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listener hậu-commit điều phối Internal Data Flywheel (UC63/UC64) và 7-Day Return Invalidation
 * (BR-56) cho Reference Price Engine.
 *
 * <p>Chạy ở {@link TransactionPhase#AFTER_COMMIT} và gọi interface {@link MarketObservationService}
 * (R1) mở transaction độc lập ({@code REQUIRES_NEW}). Mọi ngoại lệ ngoài dự kiến đều được bọc
 * {@code try-catch} ở tầng listener (bên ngoài proxy {@code REQUIRES_NEW}) để lỗi ghi dữ liệu phân
 * tích tuyệt đối không làm hỏng hoặc rollback luồng bàn giao / trả hàng của khách.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketObservationEventListener {

  private final MarketObservationService marketObservationService;

  /** Nạp quan sát {@code SOLD_TRANSACTION / INTERNAL_SALE} sau khi giao dịch bàn giao commit. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onConsignmentSaleCompleted(ConsignmentSaleCompletedEvent event) {
    try {
      marketObservationService.recordCompletedSaleObservation(
          event.saleId(), event.consignmentItemId(), event.soldPriceVnd(), event.completedAt());
    } catch (RuntimeException ex) {
      log.error(
          "[ReferencePriceFlywheel] Không thể nạp quan sát SOLD_TRANSACTION cho saleId={}"
              + " (consignmentItemId={}); giao dịch bàn giao vẫn thành công.",
          event.saleId(),
          event.consignmentItemId(),
          ex);
    }
  }

  /** Loại trừ quan sát {@code INTERNAL_SALE} khi yêu cầu trả hàng 7 ngày được chấp nhận (BR-56). */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onConsignmentSaleReturned(ConsignmentSaleReturnedEvent event) {
    try {
      marketObservationService.excludeReturnedSaleObservation(
          event.saleId(), event.returnRequestId(), event.returnedAt());
    } catch (RuntimeException ex) {
      log.error(
          "[ReferencePriceFlywheel] Không thể loại trừ quan sát cho saleId={} sau trả hàng"
              + " returnRequestId={}; luồng trả hàng vẫn thành công.",
          event.saleId(),
          event.returnRequestId(),
          ex);
    }
  }
}
