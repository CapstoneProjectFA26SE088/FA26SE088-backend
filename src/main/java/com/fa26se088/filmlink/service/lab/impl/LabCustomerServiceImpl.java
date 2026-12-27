package com.fa26se088.filmlink.service.lab.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.request.SearchLabCustomerRequest;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerOrderResponse;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.lab.LabCustomerService;
import com.fa26se088.filmlink.utils.PageableUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC14: khách hàng của lab. */
@Service
@RequiredArgsConstructor
public class LabCustomerServiceImpl implements LabCustomerService {

  private final LabAccessService labAccessService;
  private final LabCustomerReader labCustomerReader;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabCustomerResponse> getMyCustomers(
      Long ownerAccountId, SearchLabCustomerRequest request, Pageable pageable) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    return PageResponse.from(
        labCustomerReader.findCustomers(
            lab.getId(), request.q(), PageableUtils.unsorted(pageable)));
  }

  /** BR-44: khách chỉ có đơn ở lab khác trả 404 như tài khoản không tồn tại. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabCustomerOrderResponse> getMyCustomerOrders(
      Long ownerAccountId, Long customerAccountId, Pageable pageable) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    Page<LabCustomerOrderResponse> orders =
        labCustomerReader.findOrders(
            lab.getId(), customerAccountId, PageableUtils.unsorted(pageable));
    if (orders.getTotalElements() == 0) {
      throw new BusinessException(
          ErrorCode.LAB_CUSTOMER_NOT_FOUND, "Không tìm thấy khách hàng này trong lab của bạn.");
    }
    return PageResponse.from(orders);
  }
}
