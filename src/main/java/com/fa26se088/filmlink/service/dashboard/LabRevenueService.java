package com.fa26se088.filmlink.service.dashboard;

import com.fa26se088.filmlink.dto.dashboard.request.RevenueGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueOrderResponse;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Service báo cáo doanh thu và danh sách đơn đóng của Film Lab (UC15, BR-10, BR-20). */
public interface LabRevenueService {

  /** Báo cáo tổng hợp doanh thu, phân rã và chuỗi thời gian của Film Lab đang sở hữu. */
  LabRevenueReportResponse getMyRevenue(
      LocalDate from,
      LocalDate to,
      RevenueGranularity granularity,
      AuthenticatedAccount ownerAccount);

  /** Danh sách đơn dịch vụ đóng đứng sau báo cáo doanh thu (lọc tuỳ chọn, không trùng dòng). */
  Page<LabRevenueOrderResponse> getMyRevenueOrders(
      LocalDate from,
      LocalDate to,
      PaymentMethod paymentMethod,
      Long serviceTypeId,
      Pageable pageable,
      AuthenticatedAccount ownerAccount);
}
