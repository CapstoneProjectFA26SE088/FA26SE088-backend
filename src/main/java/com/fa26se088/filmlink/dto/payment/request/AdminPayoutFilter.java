package com.fa26se088.filmlink.dto.payment.request;

import com.fa26se088.filmlink.entity.payment.enums.PayoutRecipientType;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import java.time.Instant;

/** Bộ lọc tra cứu danh sách đợt chi trả toàn hệ thống cho Admin (UC35, UC36, UC64). */
public record AdminPayoutFilter(
    PayoutStatus status,
    PayoutRecipientType recipientType,
    Long filmLabId,
    String payoutCode,
    Instant from,
    Instant to) {}
