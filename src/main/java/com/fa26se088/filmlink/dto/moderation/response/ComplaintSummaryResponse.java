package com.fa26se088.filmlink.dto.moderation.response;

import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintStatus;
import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import java.time.Instant;

/** Tóm tắt khiếu nại cho danh sách cá nhân (UC51) và hàng đợi Admin (UC52). */
public record ComplaintSummaryResponse(
    Long id,
    String complaintCode,
    Long serviceOrderId,
    String orderCode,
    Long consignmentSaleId,
    Long filmLabId,
    String labName,
    Long raisedByAccountId,
    ComplaintType complaintType,
    ComplaintStatus status,
    ComplaintConclusion conclusion,
    Long refundAmountVnd,
    boolean commissionWaived,
    Instant informationDueAt,
    Instant resolvedAt,
    Instant createdAt) {}
