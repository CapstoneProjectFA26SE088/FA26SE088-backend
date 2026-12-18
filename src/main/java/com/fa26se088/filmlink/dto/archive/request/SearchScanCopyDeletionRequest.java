package com.fa26se088.filmlink.dto.archive.request;

import com.fa26se088.filmlink.entity.archive.enums.ScanCopyDeletionState;
import com.fa26se088.filmlink.utils.PageableUtils;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * UC75: bộ lọc nghĩa vụ xoá của lab, nhận qua query string.
 *
 * @param state bỏ trống = {@code ALL}
 */
public record SearchScanCopyDeletionRequest(
    ScanCopyDeletionState state,
    @Min(0) @Max(PageableUtils.MAX_PAGE) Integer page,
    @Min(1) @Max(100) Integer size) {}
