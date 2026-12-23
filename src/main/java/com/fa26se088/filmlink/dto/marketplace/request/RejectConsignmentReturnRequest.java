package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Lý do Film Lab từ chối yêu cầu trả hàng ký gửi và chuyển Admin phân xử (UC66, BR-47). */
public record RejectConsignmentReturnRequest(
    @NotBlank(message = "Vui lòng nhập ghi chú lý do từ chối yêu cầu trả hàng.")
        @Size(min = 10, max = 1000, message = "Ghi chú từ chối phải từ 10 đến 1000 ký tự.")
        String note) {}
