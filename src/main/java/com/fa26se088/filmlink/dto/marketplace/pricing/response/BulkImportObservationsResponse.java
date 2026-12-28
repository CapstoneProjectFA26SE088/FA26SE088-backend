package com.fa26se088.filmlink.dto.marketplace.pricing.response;

/** Kết quả thống kê sau khi Admin nhập hàng loạt quan sát giá thị trường bên ngoài. */
public record BulkImportObservationsResponse(
    int totalReceived,
    int importedCount,
    int skippedDuplicateCount,
    int noiseExcludedCount,
    int comboFlaggedCount) {}
