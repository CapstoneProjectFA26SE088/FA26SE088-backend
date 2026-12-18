package com.fa26se088.filmlink.dto.archive.response;

import java.time.Instant;

/**
 * Nghĩa vụ xoá bản sao scan của một đơn, phía Admin (UC75, BR-65). Các trường chung cùng nghĩa với
 * {@link ScanCopyDeletionResponse}.
 *
 * @param openComplaint đơn có khiếu nại đang mở nên việc xoá được hoãn (BR-25)
 */
public record AdminScanCopyDeletionResponse(
    LabRefResponse lab,
    Long orderId,
    String orderCode,
    Instant deliveredAt,
    Instant dueAt,
    long overdueDays,
    int reminderCount,
    Instant confirmedAt,
    long excludedSampleFrames,
    boolean openComplaint) {

  public record LabRefResponse(Long id, String name) {}
}
