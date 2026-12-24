package com.fa26se088.filmlink.dto.moderation.request;

import com.fa26se088.filmlink.entity.moderation.enums.ComplaintType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC51: yêu cầu mở khiếu nại liên quan đến tiền / đơn dịch vụ. */
public record SubmitComplaintRequest(
    @NotNull(message = "Mã đơn dịch vụ không được để trống.") Long serviceOrderId,
    @NotNull(message = "Loại khiếu nại không được để trống.") ComplaintType complaintType,
    @NotBlank(message = "Mô tả khiếu nại không được để trống.")
        @Size(min = 20, max = 2000, message = "Mô tả khiếu nại phải từ 20 đến 2000 ký tự.")
        String description) {}
