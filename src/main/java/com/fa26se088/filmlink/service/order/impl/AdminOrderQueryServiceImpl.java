package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.order.request.SearchAdminOrderRequest;
import com.fa26se088.filmlink.dto.order.response.AdminOrderSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.order.AdminOrderQueryService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC56 (N-11): danh sách đơn và cây tiến trình cho Admin. Không ghi DB, không audit. */
@Service
@RequiredArgsConstructor
public class AdminOrderQueryServiceImpl implements AdminOrderQueryService {

  private static final int DEFAULT_PAGE_SIZE = 20;

  private final ServiceOrderRepository serviceOrderRepository;
  private final AdminOrderListReader adminOrderListReader;
  private final OrderProgressDataLoader orderProgressDataLoader;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminOrderSummaryResponse> search(SearchAdminOrderRequest request) {
    if (request.from() != null && request.to() != null && request.from().isAfter(request.to())) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "from", "Thời điểm bắt đầu phải trước thời điểm kết thúc.");
    }
    PageRequest pageable =
        PageRequest.of(
            request.page() == null ? 0 : request.page(),
            request.size() == null ? DEFAULT_PAGE_SIZE : request.size());
    return PageResponse.from(adminOrderListReader.search(request, pageable, clock.instant()));
  }

  /** UC56, UC24: cùng dữ liệu và quy tắc với cây của lab, không giới hạn theo lab. */
  @Override
  @Transactional(readOnly = true)
  public LabOrderProgressResponse getProgress(Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findById(orderId)
            .orElseThrow(LabServiceOrderServiceImpl::orderNotFound);
    return LabOrderProgressAssembler.assemble(
        orderProgressDataLoader.load(order), ProgressAudience.ADMIN);
  }
}
