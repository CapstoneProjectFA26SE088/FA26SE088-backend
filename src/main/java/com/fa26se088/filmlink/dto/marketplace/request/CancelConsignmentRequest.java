package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.Size;

/** Yêu cầu huỷ lịch hẹn ký gửi, huỷ giao dịch mua hoặc báo thiết bị mất/hư hỏng (P-13). */
public record CancelConsignmentRequest(@Size(max = 300) String reason) {}
