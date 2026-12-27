package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.BulkImportObservationsRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.MarketObservationFilter;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.UpdateObservationEligibilityRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.BulkImportObservationsResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.MarketObservationResponse;
import java.time.Instant;
import org.springframework.data.domain.Pageable;

/**
 * Service quản lý dữ liệu quan sát giá thị trường (bên ngoài và Internal Data Flywheel) cho
 * Reference Price Engine (Layer 1, V4 Algo 1, BR-56).
 */
public interface MarketObservationService {

  /**
   * Nhập hàng loạt quan sát giá thị trường bên ngoài (ví dụ: Chợ Tốt, Facebook Group) qua bộ lọc
   * chuẩn hóa Layer 1 và chống trùng lặp lũy đẳng theo {@code (sourceType, externalRef)}.
   */
  BulkImportObservationsResponse importExternalObservations(
      BulkImportObservationsRequest request, Long adminAccountId);

  /** Tìm kiếm và phân trang các bản ghi quan sát giá thị trường dành cho Admin. */
  PageResponse<MarketObservationResponse> searchObservations(
      MarketObservationFilter filter, Pageable pageable);

  /**
   * Cập nhật trạng thái {@code eligibility} ({@code ELIGIBLE} / {@code NEEDS_REVIEW} / {@code
   * EXCLUDED}) cho một bản ghi quan sát giá kèm ghi nhận audit log.
   */
  MarketObservationResponse updateEligibility(
      Long observationId, UpdateObservationEligibilityRequest request, Long adminAccountId);

  /**
   * Internal Data Flywheel (UC63/UC64): nạp lũy đẳng quan sát {@code SOLD_TRANSACTION /
   * INTERNAL_SALE} từ giao dịch ký gửi đã bàn giao thành công bằng giá bán thực tế ({@code
   * soldPriceVnd}).
   */
  void recordCompletedSaleObservation(
      Long saleId, Long consignmentItemId, Long soldPriceVnd, Instant completedAt);

  /**
   * 7-Day Return Invalidation (BR-56): chuyển {@code eligibility = EXCLUDED} cho quan sát {@code
   * INTERNAL_SALE} tương ứng với giao dịch đã được chấp nhận trả hàng kèm audit log.
   */
  void excludeReturnedSaleObservation(Long saleId, Long returnRequestId, Instant returnedAt);
}
