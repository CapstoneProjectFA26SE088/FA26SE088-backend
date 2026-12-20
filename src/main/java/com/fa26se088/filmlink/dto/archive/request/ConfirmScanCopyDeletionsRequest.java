package com.fa26se088.filmlink.dto.archive.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC75: lab xác nhận đã xoá bản sao scan của một hoặc nhiều đơn.
 *
 * @param orderIds id đơn, tối đa 50; id lặp được tính một lần
 * @param note ghi chú, lưu trong audit log
 */
public record ConfirmScanCopyDeletionsRequest(
    @Schema(example = "[112, 118]")
        @NotEmpty(message = "Chọn ít nhất một đơn.")
        @Size(max = 50, message = "Mỗi lần xác nhận tối đa 50 đơn.")
        List<@NotNull @Positive Long> orderIds,
    @Schema(example = "Đã xoá trên máy trạm và ổ sao lưu.")
        @Size(max = 500, message = "Ghi chú tối đa 500 ký tự.")
        @Pattern(regexp = "[^\\x00]*", message = "Chứa ký tự không hợp lệ.")
        String note) {

  /** Ghi chú trắng thì coi như không gửi. */
  public ConfirmScanCopyDeletionsRequest {
    note = note == null || note.isBlank() ? null : note.strip();
  }
}
