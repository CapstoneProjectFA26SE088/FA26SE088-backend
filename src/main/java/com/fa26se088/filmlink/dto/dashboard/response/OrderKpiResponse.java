package com.fa26se088.filmlink.dto.dashboard.response;

import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.util.List;
import java.util.Map;

/**
 * UC56 (A5): KPI đơn hàng toàn sàn. Không có số tiền.
 *
 * @param byStatus số đơn hiện tại theo trạng thái (không theo kỳ), đủ 11 khoá
 * @param overdueNow số đơn đang quá ngày hẹn trả (không theo kỳ)
 * @param onTimeRate BR-43: 0..1 của các đơn tới hạn trong kỳ; {@code null} khi dưới 3 đơn
 * @param averageTurnaroundHours trung bình từ lúc lab nhận đơn tới lúc trả phim của các đơn trả
 *     trong kỳ; {@code null} khi không có đơn nào
 * @param labsOverdueScanDeletion UC75, BR-65: số lab hiện có ít nhất một đơn chưa xác nhận xoá bản
 *     sao scan sau hạn 7 ngày (không theo kỳ)
 * @param topLabs tối đa 5 lab có nhiều đơn đóng trong kỳ nhất
 */
public record OrderKpiResponse(
    Map<ServiceOrderStatus, Long> byStatus,
    long createdInPeriod,
    long closedInPeriod,
    CancelledOrdersResponse cancelledInPeriod,
    long overdueNow,
    Double onTimeRate,
    Double averageTurnaroundHours,
    long labsOverdueScanDeletion,
    List<TopLabResponse> topLabs) {}
