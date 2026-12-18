package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.order.request.SearchAdminOrderRequest;
import com.fa26se088.filmlink.dto.order.response.AdminOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderSummaryResponse;

/** UC56 (N-11): Admin theo dõi đơn của mọi lab. Chỉ đọc, không audit. */
public interface AdminOrderQueryService {

  /**
   * Danh sách đơn có lọc, phân trang.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code VALIDATION_ERROR} (400) khi
   *     {@code from > to}
   */
  PageResponse<AdminOrderSummaryResponse> search(SearchAdminOrderRequest request);

  /**
   * Chi tiết đơn, lab và cây tiến trình.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404)
   */
  AdminOrderDetailResponse getOrder(Long orderId);
}
