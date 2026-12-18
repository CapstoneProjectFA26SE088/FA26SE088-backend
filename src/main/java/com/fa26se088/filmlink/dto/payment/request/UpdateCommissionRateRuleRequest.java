package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Admin cập nhật tỷ lệ hoa hồng và ghi chú cho một quy tắc riêng (UC54, BR-10). */
public record UpdateCommissionRateRuleRequest(
    @NotNull(message = "Tỷ lệ hoa hồng không được để trống")
    @DecimalMin(value = "0.00", message = "Tỷ lệ hoa hồng phải từ 0% đến 30%")
    @DecimalMax(value = "30.00", message = "Tỷ lệ hoa hồng phải từ 0% đến 30%")
    @Digits(integer = 3, fraction = 2, message = "Tỷ lệ hoa hồng tối đa 2 chữ số thập phân")
    BigDecimal ratePercent,
    @Size(max = 300, message = "Ghi chú không được vượt quá 300 ký tự") String note) {}
