package com.fa26se088.filmlink.dto.moderation.request;

import com.fa26se088.filmlink.entity.moderation.enums.ComplaintParty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC52: yêu cầu Admin gửi tới Photographer hoặc Film Lab để bổ sung thông tin/bằng chứng. */
public record RequestComplaintInformationRequest(
    @NotNull(message = "Bên cần bổ sung thông tin không được để trống.")
        ComplaintParty targetParty,
    @NotBlank(message = "Nội dung yêu cầu thông tin không được để trống.")
        @Size(min = 10, max = 500, message = "Nội dung yêu cầu phải từ 10 đến 500 ký tự.")
        String message) {}
