package com.fa26se088.filmlink.dto.archive.response;

import java.time.Instant;

/**
 * Nghĩa vụ xoá bản sao scan của một đơn (UC75, BR-65).
 *
 * @param deliveredAt lúc giao scan sớm nhất của đơn
 * @param overdueDays số ngày tròn đã qua hạn; 0 khi chưa tới hạn hoặc đã xác nhận
 * @param excludedSampleFrames số khung đang có consent ảnh mẫu, lab được giữ lại (UC74)
 */
public record ScanCopyDeletionResponse(
    Long orderId,
    String orderCode,
    Instant deliveredAt,
    Instant dueAt,
    long overdueDays,
    int reminderCount,
    Instant confirmedAt,
    long excludedSampleFrames) {}
