package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.BulkImportObservationsRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.MarketObservationFilter;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.UpdateObservationEligibilityRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.BulkImportObservationsResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.MarketObservationResponse;
import org.springframework.data.domain.Pageable;

/**
 * Service quản lý và nhập dữ liệu quan sát giá thị trường bên ngoài cho Reference Price Engine
 * (Layer 1, V4 Algo 1).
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
}
