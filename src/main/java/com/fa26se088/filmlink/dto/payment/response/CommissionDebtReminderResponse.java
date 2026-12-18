package com.fa26se088.filmlink.dto.payment.response;

import com.fa26se088.filmlink.entity.payment.enums.DebtReminderType;
import java.time.Instant;

/** Một dòng lịch sử nhắc nợ tự động hoặc liên hệ thủ công của kỳ nợ hoa hồng (BR-22). */
public record CommissionDebtReminderResponse(
    Long id,
    Long commissionDebtId,
    DebtReminderType reminderType,
    Short reminderDay,
    Long contactedByAccountId,
    String contactedByEmail,
    String contactOutcome,
    Instant remindedAt) {}
