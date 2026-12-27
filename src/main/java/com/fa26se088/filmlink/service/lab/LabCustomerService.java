package com.fa26se088.filmlink.service.lab;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.request.SearchLabCustomerRequest;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerOrderResponse;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerResponse;
import org.springframework.data.domain.Pageable;

/** Khách hàng của lab (UC14, SCR-47). Chỉ đọc; chỉ dữ liệu trong đơn của lab mình (BR-44). */
public interface LabCustomerService {

  /** Khách đã có ít nhất một đơn với lab của chủ lab đang đăng nhập, đơn gần nhất trước. */
  PageResponse<LabCustomerResponse> getMyCustomers(
      Long ownerAccountId, SearchLabCustomerRequest request, Pageable pageable);

  /**
   * Lịch sử đơn của một khách tại lab, mới nhất trước.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code LAB_CUSTOMER_NOT_FOUND} khi
   *     tài khoản không có đơn nào với lab
   */
  PageResponse<LabCustomerOrderResponse> getMyCustomerOrders(
      Long ownerAccountId, Long customerAccountId, Pageable pageable);
}
