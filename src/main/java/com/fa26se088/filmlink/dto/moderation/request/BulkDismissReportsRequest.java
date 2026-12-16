package com.fa26se088.filmlink.dto.moderation.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** UH-29: bác báo cáo OPEN của một người gửi từ {@code from} tới {@code to}, tối đa 7 ngày. */
public record BulkDismissReportsRequest(
    @NotNull(message = "Thiếu người gửi báo cáo.") Long reporterAccountId,
    @NotNull(message = "Chọn thời điểm bắt đầu.") Instant from,
    @NotNull(message = "Chọn thời điểm kết thúc.") Instant to,
    @NotBlank(message = "Nhập lý do.") @Size(max = 500, message = "Lý do tối đa 500 ký tự.")
        String reason) {}
