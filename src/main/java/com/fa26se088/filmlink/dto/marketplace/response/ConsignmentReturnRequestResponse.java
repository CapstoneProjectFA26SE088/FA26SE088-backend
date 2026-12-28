package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import java.time.Instant;
import java.util.List;

/** Thông tin chi tiết yêu cầu trả hàng ký gửi (UC66, BR-56). */
public record ConsignmentReturnRequestResponse(
    Long id,
    Long consignmentSaleId,
    String saleCode,
    Long buyerAccountId,
    Long filmLabId,
    String reason,
    ConsignmentReturnRequestStatus status,
    String labResponseNote,
    Instant respondedAt,
    Instant createdAt,
    List<ConsignmentReturnPhotoResponse> photos) {}
