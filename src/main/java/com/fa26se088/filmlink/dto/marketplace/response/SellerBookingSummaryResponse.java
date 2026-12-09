package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import java.time.Instant;

/** Lịch hẹn ký gửi trong danh sách của người bán. */
public record SellerBookingSummaryResponse(
    Long id,
    String bookingCode,
    Long filmLabId,
    String labName,
    Instant slotStartAt,
    Instant slotEndAt,
    ConsignmentBookingStatus status,
    Instant checkedInAt,
    int itemCount) {}
