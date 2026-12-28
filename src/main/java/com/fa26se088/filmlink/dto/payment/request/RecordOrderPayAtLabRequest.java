package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** UC31: yêu cầu ghi nhận lab đã thu tiền tại quầy (PAY_AT_LAB) cho Service Order. */
public record RecordOrderPayAtLabRequest(
    @NotNull(message = "Số tiền thu tại lab không được để trống.")
        @Positive(message = "Số tiền thu tại lab phải lớn hơn 0.")
        Long amountVnd,
    Instant collectedAt,
    @Size(max = 300, message = "Ghi chú không được vượt quá 300 ký tự.") String note) {}
