package com.fa26se088.filmlink.dto.dashboard.response;

import java.time.Instant;

/**
 * UC56 (A5): số liệu trang tổng quan của Admin. Mỗi nhóm số liệu là một khối riêng; khối {@code
 * finance} (BE2-02) sẽ là một trường mới cạnh {@code orders}.
 */
public record AdminDashboardOverviewResponse(
    Instant from, Instant to, OrderKpiResponse orders, Instant generatedAt) {}
