package com.fa26se088.filmlink.dto.order.response;

/**
 * Chi tiết đơn cho Admin (UC56, N-11).
 *
 * @param order cùng nội dung với chi tiết đơn trả cho chủ lab
 * @param progress cây tiến trình (N-10); {@code actions} chỉ có thể chứa {@code REVERT_STAGE}
 */
public record AdminOrderDetailResponse(
    LabServiceOrderResponse order,
    AdminOrderLabResponse lab,
    LabOrderProgressResponse progress) {}
