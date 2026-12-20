package com.fa26se088.filmlink.dto.archive.request;

import com.fa26se088.filmlink.utils.PageableUtils;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

/**
 * UC75: bộ lọc nghĩa vụ xoá của mọi lab cho Admin, nhận qua query string.
 *
 * @param overdueOnly {@code true}: chỉ đơn đã bị gắn cờ (chưa xác nhận sau hạn 7 ngày)
 */
public record SearchAdminScanCopyDeletionRequest(
    Boolean overdueOnly,
    @Positive Long labId,
    @Min(0) @Max(PageableUtils.MAX_PAGE) Integer page,
    @Min(1) @Max(100) Integer size) {}
