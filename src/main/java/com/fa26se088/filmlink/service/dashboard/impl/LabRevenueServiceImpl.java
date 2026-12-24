package com.fa26se088.filmlink.service.dashboard.impl;

import com.fa26se088.filmlink.dto.dashboard.request.RevenueGranularity;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueOrderResponse;
import com.fa26se088.filmlink.dto.dashboard.response.LabRevenueReportResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.dashboard.LabRevenueService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Thực thi báo cáo doanh thu và danh sách đơn đóng cho Film Lab (UC15, BR-10, BR-20). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LabRevenueServiceImpl implements LabRevenueService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final LabAccessService labAccessService;
  private final LabRevenueReader revenueReader;
  private final Clock clock;

  @Override
  public LabRevenueReportResponse getMyRevenue(
      LocalDate from,
      LocalDate to,
      RevenueGranularity granularity,
      AuthenticatedAccount ownerAccount) {
    validateDateRange(from, to);
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    RevenueGranularity resolvedGranularity =
        granularity != null ? granularity : RevenueGranularity.DAY;
    LocalDate todayVn = LocalDate.now(clock.withZone(VIETNAM_ZONE));
    return revenueReader.readRevenueReport(
        lab.getId(),
        from,
        to,
        toStartOfDay(from),
        toNextDayStart(to),
        resolvedGranularity,
        todayVn);
  }

  @Override
  public Page<LabRevenueOrderResponse> getMyRevenueOrders(
      LocalDate from,
      LocalDate to,
      PaymentMethod paymentMethod,
      Long serviceTypeId,
      Pageable pageable,
      AuthenticatedAccount ownerAccount) {
    validateDateRange(from, to);
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    Pageable safePageable = PageableUtils.unsorted(pageable);
    return revenueReader.readRevenueOrders(
        lab.getId(), toStartOfDay(from), toNextDayStart(to), paymentMethod, serviceTypeId, safePageable);
  }

  private static void validateDateRange(LocalDate from, LocalDate to) {
    if (from == null || to == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Cần cung cấp đầy đủ ngày bắt đầu (from) và ngày kết thúc (to).");
    }
    if (from.isAfter(to)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Ngày bắt đầu (from) không được lớn hơn ngày kết thúc (to).");
    }
    if (to.isAfter(from.plusMonths(12))) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Khoảng thời gian báo cáo không được vượt quá 12 tháng.");
    }
  }

  private static Instant toStartOfDay(LocalDate date) {
    return date.atStartOfDay(VIETNAM_ZONE).toInstant();
  }

  private static Instant toNextDayStart(LocalDate date) {
    return date.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant();
  }
}
