package com.fa26se088.filmlink.dto.ai.response;

/**
 * UC57: số đếm trên các ảnh hiện hành của đơn. Một ảnh có thể có nhiều loại cảnh báo, nên tổng các
 * loại có thể lớn hơn {@code withWarning}.
 */
public record ScanQualitySummaryResponse(
    int totalPreviews,
    int assessed,
    int pending,
    int withWarning,
    int blurry,
    int underexposed,
    int overexposed,
    int lowResolution) {}
