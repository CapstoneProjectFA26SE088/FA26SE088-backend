package com.fa26se088.filmlink.dto.delivery.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DEL-GEO-01: Kết quả geocoding / reverse-geocoding từ dịch vụ bản đồ (mặc định Goong).
 *
 * <p>Ánh xạ từ kết quả đầu tiên của nhà cung cấp:
 * <ul>
 *   <li>{@code formattedAddress} — địa chỉ chuẩn hóa do dịch vụ bản đồ cung cấp.
 *   <li>{@code latitude} / {@code longitude} — tọa độ trung tâm (geometry.location).
 *   <li>{@code placeId} — mã địa điểm của nhà cung cấp, dùng để tra cứu chi tiết sau này.
 *   <li>{@code province} / {@code district} / {@code ward} — có thể {@code null}.
 * </ul>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeocodeResponseDTO {

  /** Địa chỉ đã được chuẩn hóa, ví dụ: "170 Trần Duy Hưng, Cầu Giấy, Hà Nội". */
  private String formattedAddress;

  /** Vĩ độ (latitude), ví dụ: 21.0083. */
  private double latitude;

  /** Kinh độ (longitude), ví dụ: 105.8411. */
  private double longitude;

  /** Mã địa điểm của nhà cung cấp bản đồ đang dùng; mã của Goong và Google không dùng lẫn được. */
  private String placeId;

  /** Tỉnh / thành phố, {@code null} khi nhà cung cấp không trả. */
  private String province;

  /** Quận / huyện. Sau sáp nhập hành chính 2025 thường là {@code null}. */
  private String district;

  /** Phường / xã, {@code null} khi nhà cung cấp không trả. */
  private String ward;
}

