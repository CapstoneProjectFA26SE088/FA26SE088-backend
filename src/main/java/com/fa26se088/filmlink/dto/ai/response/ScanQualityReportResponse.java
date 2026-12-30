package com.fa26se088.filmlink.dto.ai.response;

import java.util.List;

/** UC57, BR-30: báo cáo chất lượng scan của một đơn, chỉ trả cho Film Lab Owner. */
public record ScanQualityReportResponse(
    Long orderId, ScanQualitySummaryResponse summary, List<ScanQualityRollResponse> rolls) {}
