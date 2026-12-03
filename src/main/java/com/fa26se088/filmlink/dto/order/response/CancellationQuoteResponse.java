package com.fa26se088.filmlink.dto.order.response;

/**
 * UC60, BR-38, MSG07: số tiền hoàn và phí nếu Photographer huỷ đơn ngay lúc này; FE hiện cho khách
 * xác nhận lần hai trước khi gọi {@code POST /api/v1/orders/{id}/cancel}. Không ghi gì vào DB.
 *
 * @param cancellable {@code true} khi đơn đang ở trạng thái Photographer được huỷ
 * @param reasonIfNot lý do không huỷ được; {@code null} khi {@code cancellable = true}
 * @param netPaidVnd số đã trả ròng của đơn
 * @param feeRatePercent tỉ lệ phí ({@code ORDER_CANCELLATION_FEE_RATE}) áp cho lần huỷ này; 0 khi
 *     huỷ trước khi lab nhận phim hoặc không huỷ được
 * @param feeVnd phí huỷ = {@code netPaidVnd × feeRatePercent / 100}, làm tròn về đồng
 * @param refundVnd số sẽ hoàn = {@code netPaidVnd − feeVnd}; 0 khi không huỷ được
 * @param filmReturnRequired {@code true} khi phim đã ở lab: sau khi huỷ lab phải trả phim (BR-25)
 */
public record CancellationQuoteResponse(
    boolean cancellable,
    String reasonIfNot,
    long netPaidVnd,
    double feeRatePercent,
    long feeVnd,
    long refundVnd,
    boolean filmReturnRequired) {}
