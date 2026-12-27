package com.fa26se088.filmlink.dto.machine.response;

import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import java.time.Instant;

/**
 * Một phần việc được xếp vào một ngày của lab (UC73). Đơn có nhiều quy trình hoặc khổ phim trong
 * cùng ngày thì mỗi cặp là một dòng.
 *
 * @param rollCount số cuộn của đơn được xếp vào ngày này
 * @param promisedReturnAt ngày hẹn trả; {@code null} khi lab chưa xác nhận lịch
 * @param atRisk đơn có nguy cơ trễ hẹn (UH-14), hoặc đơn đang xử lý mà máy phục vụ dòng này mất
 *     công suất trong ngày do sự cố
 */
public record LabScheduleOrderResponse(
    Long orderId,
    String orderCode,
    ServiceTier serviceTier,
    int rollCount,
    String filmProcessName,
    String filmFormatName,
    Instant promisedReturnAt,
    boolean atRisk) {}
