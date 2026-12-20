package com.fa26se088.filmlink.dto.dashboard.response;

/**
 * UC56 (A5): đơn huỷ trong kỳ theo nguồn; {@code total} bằng tổng ba số còn lại.
 *
 * @param byLabRejection lab từ chối (UC22)
 * @param byCustomer Photographer tự huỷ (UC60)
 * @param bySystem hệ thống huỷ (quá hạn thanh toán, lab không phản hồi, hết máy, 0 cuộn…), gồm cả
 *     khách từ chối ngày hẹn mới (UC72)
 */
public record CancelledOrdersResponse(
    long total, long byLabRejection, long byCustomer, long bySystem) {}
