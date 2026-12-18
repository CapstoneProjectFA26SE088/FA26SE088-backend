package com.fa26se088.filmlink.service.dashboard.impl;

import com.fa26se088.filmlink.dto.dashboard.request.DashboardPeriodRequest;
import com.fa26se088.filmlink.dto.dashboard.response.AdminDashboardOverviewResponse;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.dashboard.AdminDashboardService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC56 (A5): chốt kỳ xem rồi giao cho {@link OrderKpiReader}. */
@Service
@RequiredArgsConstructor
public class AdminDashboardServiceImpl implements AdminDashboardService {

  static final Duration DEFAULT_PERIOD = Duration.ofDays(30);
  static final Duration MAX_PERIOD = Duration.ofDays(366);

  private final OrderKpiReader orderKpiReader;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public AdminDashboardOverviewResponse getOverview(DashboardPeriodRequest request) {
    Instant now = clock.instant();
    Instant to = request.to() == null ? now : request.to();
    Instant from = request.from() == null ? to.minus(DEFAULT_PERIOD) : request.from();
    if (from.isAfter(to)) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "from", "Thời điểm bắt đầu phải trước thời điểm kết thúc.");
    }
    if (Duration.between(from, to).compareTo(MAX_PERIOD) > 0) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "from",
          "Khoảng thời gian tối đa " + MAX_PERIOD.toDays() + " ngày.");
    }
    return new AdminDashboardOverviewResponse(from, to, orderKpiReader.read(from, to, now), now);
  }
}
