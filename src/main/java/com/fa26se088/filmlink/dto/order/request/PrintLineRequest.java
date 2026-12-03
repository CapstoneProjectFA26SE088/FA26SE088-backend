package com.fa26se088.filmlink.dto.order.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * UC20, BR-63: một dòng in khi báo giá / tạo đơn.
 *
 * @param quantity số tấm, 1..500 ({@code ck_order_print_lines_quantity})
 * @param rollSequence in từ cuộn thứ mấy (1-based, theo thứ tự {@code rolls} trong request); {@code
 *     null} = in cho cả đơn
 */
public record PrintLineRequest(
    @NotNull Long printSizeId,
    @NotNull @Min(1) @Max(500) Short quantity,
    @Min(1) @Max(20) Short rollSequence) {}
