package com.fa26se088.filmlink.dto.masterdata.response;

import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;

/**
 * Khổ ảnh in trả cho client và cho domain khác (BR-16, BR-63).
 *
 * @param status ACTIVE / DISCONTINUED; API công khai chỉ trả ACTIVE
 */
public record PrintSizeResponse(
    Long id,
    String code,
    String displayName,
    String description,
    Short widthMm,
    Short heightMm,
    CatalogStatus status) {}
