package com.fa26se088.filmlink.dto.marketplace.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Yêu cầu cập nhật thông tin tin đăng ký gửi của Film Lab (UC48, BR-52). */
public record UpdateConsignmentListingRequest(
    @NotBlank(message = "Tiêu đề tin đăng không được để trống.")
        @Size(min = 10, max = 150, message = "Tiêu đề tin đăng phải có độ dài từ 10 đến 150 ký tự.")
        String title,
    @NotBlank(message = "Mô tả tin đăng không được để trống.")
        @Size(min = 50, max = 3000, message = "Mô tả tin đăng phải có độ dài từ 50 đến 3000 ký tự.")
        String description,
    @NotNull(message = "Cần chỉ rõ hình thức nhận thiết bị tại Lab.") Boolean isPickupAtLab,
    @NotNull(message = "Cần chỉ rõ hình thức giao hàng tận nơi.") Boolean isDeliveryAvailable,
    @NotNull(message = "Cần cung cấp phiên bản tin đăng (version) để kiểm tra đồng thời.")
        Integer version) {}
