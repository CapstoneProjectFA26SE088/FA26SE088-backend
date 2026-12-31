package com.fa26se088.filmlink.dto.ai.response;

/**
 * UC57: số đếm trên các ảnh hiện hành của đơn. Một ảnh có thể có nhiều loại cảnh báo, nên tổng các
 * loại có thể lớn hơn {@code withWarning}. {@code blurry} … {@code lowResolution} đếm theo thuật toán.
 *
 * @param withWarning số ảnh còn cảnh báo sau khi LLM xác nhận lại
 * @param withWarningBeforeAi số ảnh thuật toán cảnh báo
 * @param dismissedByAi số ảnh LLM cho là không lỗi mờ / phơi sáng (vẫn có thể còn cảnh báo độ phân giải)
 * @param unverified số ảnh có lỗi mờ / phơi sáng chưa được LLM xác nhận
 */
public record ScanQualitySummaryResponse(
    int totalPreviews,
    int assessed,
    int pending,
    int withWarning,
    int blurry,
    int underexposed,
    int overexposed,
    int lowResolution,
    int withWarningBeforeAi,
    int dismissedByAi,
    int unverified) {}
