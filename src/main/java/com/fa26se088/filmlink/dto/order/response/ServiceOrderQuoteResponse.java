package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import java.time.Instant;
import java.util.List;

/**
 * UC20: báo giá tạm tính, không ghi DB. {@code estimatedTotalVnd = subtotalVnd + printSubtotalVnd
 * + expressSurchargeVnd + deliveryFeeVnd}; ở giai đoạn này phí giao phim luôn 0.
 *
 * @param serviceTier hạng của báo giá này (BR-61)
 * @param subtotalVnd tổng tiền các cuộn (không gồm tiền in và phụ phí Express)
 * @param expressSurchargeVnd BR-63: tổng phụ phí Express của các cuộn; 0 với hạng STANDARD
 * @param printLines BR-63: các dòng in theo thứ tự trong request; rỗng khi không in
 * @param printSubtotalVnd BR-63: tổng tiền in
 * @param expectedReturnAt STANDARD (BR-60): ước lượng = thời điểm báo giá + số ngày trả lớn nhất
 *     trong các gói; EXPRESS (BR-61): thời điểm báo giá + số ngày làm việc cam kết của lab
 */
public record ServiceOrderQuoteResponse(
    ServiceTier serviceTier,
    List<FilmRollQuoteResponse> rolls,
    long subtotalVnd,
    long expressSurchargeVnd,
    long deliveryFeeVnd,
    long estimatedTotalVnd,
    Instant expectedReturnAt,
    List<PrintLineQuoteResponse> printLines,
    long printSubtotalVnd) {}
