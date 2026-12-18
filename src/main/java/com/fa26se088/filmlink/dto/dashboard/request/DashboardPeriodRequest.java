package com.fa26se088.filmlink.dto.dashboard.request;

import com.fa26se088.filmlink.dto.common.validation.InstantRange;
import java.time.Instant;

/**
 * UC56 (A5): kỳ xem số liệu {@code [from, to)}, nhận qua query string.
 *
 * @param from mặc định {@code to} trừ 30 ngày
 * @param to mặc định thời điểm hiện tại
 */
public record DashboardPeriodRequest(@InstantRange Instant from, @InstantRange Instant to) {}
