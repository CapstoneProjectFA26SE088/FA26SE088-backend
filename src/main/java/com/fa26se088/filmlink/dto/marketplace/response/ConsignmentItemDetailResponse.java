package com.fa26se088.filmlink.dto.marketplace.response;

import java.util.List;

/** Chi tiết thiết bị ký gửi: lịch sử đề xuất giá và biên bản kiểm định. */
public record ConsignmentItemDetailResponse(
    ConsignmentItemOverviewResponse item,
    String sellerName,
    String sellerPhone,
    String sellerDescription,
    List<PriceOfferResponse> offers,
    ConditionReportResponse conditionReport) {}
