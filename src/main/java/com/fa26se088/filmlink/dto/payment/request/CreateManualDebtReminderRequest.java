package com.fa26se088.filmlink.dto.payment.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Admin ghi nhận kết quả liên hệ nhắc nợ thủ công từ ngày quá hạn thứ 11 (BR-22). */
public record CreateManualDebtReminderRequest(
    @NotBlank(message = "Kết quả liên hệ nhắc nợ không được để trống")
    @Size(max = 1000, message = "Kết quả liên hệ nhắc nợ tối đa 1000 ký tự")
    String contactOutcome) {}
