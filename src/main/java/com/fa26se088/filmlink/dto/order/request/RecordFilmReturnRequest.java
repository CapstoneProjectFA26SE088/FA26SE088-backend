package com.fa26se088.filmlink.dto.order.request;

import com.fa26se088.filmlink.entity.order.enums.FilmReturnMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UC27: part {@code data} (JSON) của {@code POST /api/v1/lab/orders/{id}/film-return}. Ảnh bằng
 * chứng trả phim gửi ở part {@code photos}.
 *
 * @param keepNegativesAtLab {@code true} = lab giữ âm bản; {@code false} = trả phim (bắt buộc 1–10
 *     ảnh)
 * @param note ghi chú bàn giao, tối đa 500 ký tự
 * @param returnMethod hình thức trả phim ({@code PICKUP_AT_LAB} mặc định | {@code SHIPMENT})
 * @param returnAddressLine địa chỉ nhận lại phim khi {@code SHIPMENT} (ghi đè địa chỉ trên đơn)
 * @param returnDistrict quận/huyện nhận lại phim khi {@code SHIPMENT}
 * @param returnProvince tỉnh/thành phố nhận lại phim khi {@code SHIPMENT}
 * @param returnPhone số điện thoại nhận lại phim khi {@code SHIPMENT}
 */
public record RecordFilmReturnRequest(
    @NotNull(message = "Cần chọn trả phim tại lab hay lab giữ âm bản.") Boolean keepNegativesAtLab,
    @Size(max = 500, message = "Ghi chú tối đa 500 ký tự.") String note,
    FilmReturnMethod returnMethod,
    @Size(max = 255, message = "Địa chỉ nhận lại phim tối đa 255 ký tự.") String returnAddressLine,
    @Size(max = 100, message = "Quận/huyện nhận lại phim tối đa 100 ký tự.") String returnDistrict,
    @Size(max = 100, message = "Tỉnh/thành nhận lại phim tối đa 100 ký tự.") String returnProvince,
    @Size(max = 15, message = "Số điện thoại nhận lại phim tối đa 15 ký tự.") String returnPhone) {

  public RecordFilmReturnRequest(Boolean keepNegativesAtLab, String note) {
    this(keepNegativesAtLab, note, null, null, null, null, null);
  }
}
