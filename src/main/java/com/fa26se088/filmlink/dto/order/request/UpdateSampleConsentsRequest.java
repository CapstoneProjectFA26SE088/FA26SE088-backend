package com.fa26se088.filmlink.dto.order.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC74: cấp và thu hồi consent ảnh mẫu theo khung. Tổng hai danh sách tối đa 50 id, một id không
 * được nằm ở cả hai (kiểm trong service).
 *
 * @param grant id khung cần cấp; bỏ trống = không cấp
 * @param revoke id khung cần thu hồi; bỏ trống = không thu hồi
 */
public record UpdateSampleConsentsRequest(
    @Schema(example = "[901, 902]") @Size(max = 50) List<@NotNull @Positive Long> grant,
    @Schema(example = "[903]") @Size(max = 50) List<@NotNull @Positive Long> revoke) {

  public UpdateSampleConsentsRequest {
    grant = grant == null ? List.of() : grant;
    revoke = revoke == null ? List.of() : revoke;
  }
}
