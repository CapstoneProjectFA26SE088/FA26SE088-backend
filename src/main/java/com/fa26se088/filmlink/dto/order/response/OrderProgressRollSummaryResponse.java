package com.fa26se088.filmlink.dto.order.response;

/**
 * UC23, UC26 (N-10): đếm cuộn của đơn theo trạng thái.
 *
 * @param total mọi cuộn của đơn, gồm cả cuộn lab chưa đếm ({@code DECLARED})
 * @param readyForDelivery số cuộn {@code RECEIVED} đủ điều kiện giao scan (BR-08)
 */
public record OrderProgressRollSummaryResponse(
    int total, int received, int notReceived, int damaged, int readyForDelivery) {}
