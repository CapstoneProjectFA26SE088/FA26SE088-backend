package com.fa26se088.filmlink.dto.moderation.request;

import com.fa26se088.filmlink.entity.moderation.enums.ComplaintConclusion;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC52: phán quyết giải quyết khiếu nại của Admin. */
public record ResolveComplaintRequest(
    @NotNull(message = "Kết luận phán quyết không được để trống.")
        ComplaintConclusion conclusion,
    @NotBlank(message = "Lý do phán quyết không được để trống.")
        @Size(min = 20, max = 2000, message = "Lý do phán quyết phải từ 20 đến 2000 ký tự.")
        String reason,
    @Min(value = 0, message = "Số tiền hoàn không được âm.") Long refundAmountVnd,
    Boolean waiveCommission) {}
