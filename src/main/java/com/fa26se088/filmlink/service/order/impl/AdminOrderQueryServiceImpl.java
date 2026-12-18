package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.order.request.SearchAdminOrderRequest;
import com.fa26se088.filmlink.dto.order.response.AdminOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderLabResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderSummaryResponse;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.order.AdminOrderQueryService;
import com.fa26se088.filmlink.service.order.LabServiceOrderService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC56 (N-11): danh sách và chi tiết đơn cho Admin. Không ghi DB, không audit. */
@Service
@RequiredArgsConstructor
public class AdminOrderQueryServiceImpl implements AdminOrderQueryService {

  private static final int DEFAULT_PAGE_SIZE = 20;

  private final ServiceOrderRepository serviceOrderRepository;
  private final AdminOrderListReader adminOrderListReader;
  private final LabServiceOrderService labServiceOrderService;
  private final OrderProgressDataLoader orderProgressDataLoader;
  private final FilmLabService filmLabService;
  private final UserAccountService userAccountService;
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

  /** Nội dung đơn lấy đúng từ luồng của lab ({@link LabServiceOrderService#getOrderForAdmin}). */
  @Override
  @Transactional(readOnly = true)
  public AdminOrderDetailResponse getOrder(Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findById(orderId)
            .orElseThrow(LabServiceOrderServiceImpl::orderNotFound);
    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    return new AdminOrderDetailResponse(
        labServiceOrderService.getOrderForAdmin(orderId),
        new AdminOrderLabResponse(
            lab.id(),
            lab.labName(),
            lab.ownerAccountId(),
            userAccountService.getCurrentAccount(lab.ownerAccountId()).email()),
        LabOrderProgressAssembler.assemble(
            orderProgressDataLoader.load(order), ProgressAudience.ADMIN));
  }
}
