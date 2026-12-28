package com.fa26se088.filmlink.dto.marketplace.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Yêu cầu Film Lab đề xuất giảm giá cho tin đăng ký gửi đang mở bán (UC48, BR-52). */
public record ProposeListingPriceReductionRequest(
    @NotNull(message = "Giá đề xuất mới không được để trống.")
        @Min(value = 1, message = "Giá đề xuất mới phải lớn hơn 0 VND.")
        @Max(value = 500_000_000L, message = "Giá đề xuất mới không được vượt quá 500.000.000 VND.")
        Long newPriceVnd,
    @NotBlank(message = "Lý do đề xuất giảm giá không được để trống.")
        @Size(
            min = 20,
            max = 1000,
            message = "Lý do đề xuất giảm giá phải có độ dài từ 20 đến 1000 ký tự.")
        String justification,
    Long referenceSnapshotId,
    @Size(max = 500, message = "Lý do ngoại lệ giá không được vượt quá 500 ký tự.")
        String exceptionReason) {

  @JsonCreator
  public ProposeListingPriceReductionRequest {}

  /** Constructor tương thích ngược khi bỏ qua snapshot giá tham khảo và lý do ngoại lệ. */
  public ProposeListingPriceReductionRequest(Long newPriceVnd, String justification) {
    this(newPriceVnd, justification, null, null);
  }
}
