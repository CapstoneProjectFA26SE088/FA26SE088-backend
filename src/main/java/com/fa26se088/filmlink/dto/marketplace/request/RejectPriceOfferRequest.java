package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.Size;

/** Lý do tuỳ chọn khi từ chối đề xuất giá ký gửi và chấm dứt thương lượng (UC47, UH-45). */
public record RejectPriceOfferRequest(@Size(max = 500) String reason) {}
