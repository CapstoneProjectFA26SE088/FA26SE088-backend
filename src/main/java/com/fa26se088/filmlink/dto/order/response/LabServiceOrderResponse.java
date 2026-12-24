package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * Chi tiết Service Order trả cho Film Lab Owner (UC22, UC23), kèm các cuộn (giá đã chụp, trạng
 * thái), Photographer và các lần bàn giao phim (BR-25, link ảnh có chữ ký 15 phút). Địa chỉ / khung
 * giờ lấy phim chỉ có giá trị khi {@code filmHandoverMethod = PICKUP}. {@code finalTotalVnd} và
 * {@code priceLockedAt} có giá trị sau khi lab xác nhận nhận phim (UC23).
 *
 * <p>{@code promisedReturnAt}, {@code machineAssignmentConfirmedAt} có giá trị sau khi lab xác
 * nhận ngày hẹn trả (UC69); {@code stages} là timeline công đoạn (BR-07), cũ nhất trước.
 *
 * <p>{@code deliveredAt}, {@code keepNegativesAtLab} có giá trị sau khi lab trả phim / giữ âm bản
 * (UC27); {@code closedAt} sau khi Photographer xác nhận đã nhận (UC28). {@code cancelledAt},
 * {@code cancellationReason} có giá trị khi Photographer huỷ đơn (UC60); {@code rejectionReason}
 * có giá trị khi Lab từ chối đơn (UC22).
 *
 * <p>{@code filmReturnPending} (BR-25): {@code true} khi đơn đã huỷ sau khi lab nhận phim và lab
 * chưa ghi nhận trả phim cho khách ({@code POST /api/v1/lab/orders/{id}/film-return}).
 *
 * <p>{@code printLines} (BR-63): các dòng in (giá đã chụp, cờ {@code billable}); {@code
 * printSubtotalVnd} = tổng tiền các dòng {@code billable}.
 *
 * <p>{@code outstandingVnd} (BR-18): số khách còn phải trả thêm = {@code max(0, finalTotalVnd −
 * số đã trả ròng)}; {@code null} khi đơn chưa chốt giá, không phải {@code ONLINE} hoặc đã huỷ.
 *
 * <p>Chưa có shipment (task sau).
 */
public record LabServiceOrderResponse(
    Long id,
    String orderCode,
    ServiceOrderStatus status,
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
    Instant machineAssignmentConfirmedAt,
    Instant labResponseDueAt,
    Instant acceptedAt,
    Instant deliveredAt,
    Instant closedAt,
    Instant cancelledAt,
    String rejectionReason,
    String cancellationReason,
    boolean keepNegativesAtLab,
    OrderPhotographerResponse photographer,
    List<FilmRollResponse> rolls,
    List<FilmHandoverResponse> handovers,
    List<ProcessingStageRecordResponse> stages,
    List<OrderScheduleChangeResponse> scheduleChanges,
    Instant createdAt,
    boolean filmReturnPending,
    List<OrderPrintLineResponse> printLines,
    long printSubtotalVnd,
    Long outstandingVnd,
    PayAtLabCollectionResponse payAtLabCollection) {}
