package com.fa26se088.filmlink.dto.marketplace.request;

import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentExpiryChoice;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Lựa chọn của người bán khi tin đăng ký gửi đến hạn 60 ngày (UC65, BR-53). */
public record ConsignmentExpiryChoiceRequest(
    @NotNull(message = "Vui lòng chọn phương án xử lý khi tin đăng hết hạn.")
        ConsignmentExpiryChoice choice,
    @Min(value = 1, message = "Giá đề xuất mới phải lớn hơn 0 VND.")
        @Max(value = 500_000_000, message = "Giá đề xuất mới không được vượt quá 500.000.000 VND.")
        Long newPriceVnd,
    @Size(max = 500, message = "Lý do đề xuất giảm giá không được vượt quá 500 ký tự.")
        String justification) {}
