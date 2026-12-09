package com.fa26se088.filmlink.dto.marketplace.response;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;

/** Tóm tắt tin đăng gắn với thiết bị ký gửi. */
public record ListingBriefResponse(Long id, ConsignmentListingStatus status, Long priceVnd) {}
