package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * Chi tiết Service Order trả cho Photographer (UC25): thông tin đơn, lab (tên, địa chỉ), các cuộn
 * (giá đã chụp, trạng thái), dòng thời gian công đoạn (BR-07, cũ nhất trước), các lần bàn giao
 * phim (BR-25).
 *
 * <p>DTO riêng cho Photographer, <b>không</b> dùng lại {@link LabServiceOrderResponse}: không có
 * dữ liệu nội bộ của lab (người ghi công đoạn, người thực hiện bàn giao, {@code labResponseDueAt},
 * {@code machineAssignmentConfirmedAt}, thông tin chủ lab).
 *
 * @param lab {@code null} nếu không đọc được lab (không xảy ra với dữ liệu hợp lệ)
 * @param keepNegativesAtLab {@code true} khi lab giữ âm bản theo yêu cầu thay vì trả phim (UC27)
 * @param cancelledAt thời điểm huỷ đơn (UC60); {@code null} khi đơn chưa huỷ
 * @param cancellationReason lý do huỷ do Photographer nhập (UC60)
 * @param cancellationFeeVnd phí huỷ (BR-38): 0 khi huỷ trước khi lab nhận phim hoặc hệ thống huỷ;
 *     {@code ORDER_CANCELLATION_FEE_RATE}% số đã trả khi Photographer huỷ sau khi lab nhận phim
 * @param payment thông tin thanh toán; hiện luôn {@code null} (chờ contract thanh toán, FA26-157)
 * @param filmReturnPending BR-25: {@code true} khi đơn đã huỷ sau khi lab nhận phim và lab chưa ghi
 *     nhận trả phim cho khách
 * @param printLines BR-63: các dòng in (giá đã chụp), kèm cờ {@code billable}
 * @param printSubtotalVnd BR-63: tổng tiền các dòng in có {@code billable = true}
 * @param outstandingVnd BR-18: số còn phải trả thêm (top-up) = {@code max(0, finalTotalVnd −
 *     số đã trả ròng)}; {@code null} khi đơn chưa chốt giá, không phải {@code ONLINE} hoặc đã huỷ.
 *     Khách trả qua {@code POST /api/v1/payments/by-order/{id}/payment-url}
 */
public record ServiceOrderDetailResponse(
    Long id,
    String orderCode,
    ServiceOrderStatus status,
    FilmLabBriefResponse lab,
    ServiceTier serviceTier,
    FilmHandoverMethod filmHandoverMethod,
    PaymentMethod paymentMethod,
    String specialRequest,
    String customerAddressLine,
    String customerDistrict,
    String customerProvince,
    String customerPhone,
    Instant pickupWindowStartAt,
    Instant pickupWindowEndAt,
    Long estimatedTotalVnd,
    Long finalTotalVnd,
    Instant priceLockedAt,
    Instant expectedReturnAt,
    Instant promisedReturnAt,
    Instant acceptedAt,
    Instant deliveredAt,
    Instant closedAt,
    Instant cancelledAt,
    String cancellationReason,
    Long cancellationFeeVnd,
    boolean keepNegativesAtLab,
    List<FilmRollResponse> rolls,
    List<ProcessingStageRecordResponse> stages,
    List<OrderFilmHandoverResponse> handovers,
    List<OrderScheduleChangeResponse> scheduleChanges,
    Object payment,
    Instant createdAt,
    boolean filmReturnPending,
    List<OrderPrintLineResponse> printLines,
    long printSubtotalVnd,
    Long outstandingVnd,
    PayAtLabCollectionResponse payAtLabCollection) {}
