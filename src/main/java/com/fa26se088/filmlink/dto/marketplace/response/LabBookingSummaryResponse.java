package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import java.time.Instant;

/** Lịch hẹn ký gửi trong ngày của lab (SCR-37). */
public record LabBookingSummaryResponse(
    Long id,
    String bookingCode,
    Long sellerAccountId,
    String sellerName,
    Instant slotStartAt,
    ConsignmentBookingStatus status,
    String itemName) {}
