package com.fa26se088.filmlink.service.delivery;

import com.fa26se088.filmlink.dto.delivery.response.AddressSuggestionResponse;
import com.fa26se088.filmlink.dto.delivery.response.GeocodeResponseDTO;
import java.util.List;

/**
 * DEL-GEO-01: Dịch vụ Geocoding, gọi dịch vụ bản đồ đang chọn qua {@code client/maps} (mặc định
 * Goong).
 *
 * <ul>
 *   <li><b>Forward geocoding</b>: địa chỉ văn bản → tọa độ ({@link #geocodeAddress}).
 *   <li><b>Reverse geocoding</b>: tọa độ → địa chỉ văn bản ({@link #reverseGeocode}).
 *   <li><b>Gợi ý địa chỉ</b> khi gõ ({@link #autocomplete}, N-01).
 *   <li><b>Chi tiết theo placeId</b>: server lấy tọa độ của gợi ý đã chọn ({@link #placeDetail},
 *       N-02).
 * </ul>
 *
 * <p>Cả bốn đều ném {@link com.fa26se088.filmlink.exception.BusinessException}: 503 {@code
 * GEOCODING_SERVICE_UNAVAILABLE} khi chưa có key, key bị từ chối hoặc nhà cung cấp không hỗ trợ; 502
 * {@code GEOCODING_API_ERROR} khi lỗi mạng, timeout, hết hạn mức; 400 {@code VALIDATION_ERROR} khi
 * tham số sai.
 */
public interface GeocodingService {

  /**
   * Chuyển địa chỉ văn bản thành tọa độ địa lý (Forward Geocoding).
   *
   * @param address địa chỉ tự do, nên có tỉnh / thành phố để tăng độ chính xác.
   * @return {@link GeocodeResponseDTO} của kết quả đầu tiên; không có kết quả thì 404 {@code
   *     GEOCODING_NO_RESULT}.
   */
  GeocodeResponseDTO geocodeAddress(String address);

  /**
   * Chuyển tọa độ địa lý thành địa chỉ văn bản (Reverse Geocoding).
   *
   * @param lat vĩ độ, phạm vi hợp lệ [-90, 90].
   * @param lng kinh độ, phạm vi hợp lệ [-180, 180].
   * @return {@link GeocodeResponseDTO} của kết quả đầu tiên; không có kết quả thì 404 {@code
   *     GEOCODING_NO_RESULT}.
   */
  GeocodeResponseDTO reverseGeocode(double lat, double lng);

  /**
   * N-01: gợi ý địa chỉ khi người dùng gõ.
   *
   * @param input phần địa chỉ đã gõ, 3–200 ký tự sau khi cắt khoảng trắng.
   * @param sessionToken phiên gõ, tuỳ chọn, tối đa 100 ký tự gồm chữ, số và {@code -}.
   * @param lat vĩ độ để ưu tiên gợi ý gần, tuỳ chọn, phải đi cùng {@code lng}.
   * @param lng kinh độ để ưu tiên gợi ý gần, tuỳ chọn, phải đi cùng {@code lat}.
   * @param limit số gợi ý tối đa, 1–10.
   * @return danh sách gợi ý, rỗng khi không có (không ném 404).
   */
  List<AddressSuggestionResponse> autocomplete(
      String input, String sessionToken, Double lat, Double lng, int limit);

  /**
   * N-02: chi tiết địa điểm theo {@code placeId}, để tọa độ do server lấy từ dịch vụ bản đồ chứ
   * không do người dùng gõ.
   *
   * @param placeId mã địa điểm lấy từ {@link #autocomplete}, tối đa 300 ký tự.
   * @param sessionToken phiên gõ đã dùng ở {@link #autocomplete}, tuỳ chọn.
   * @return {@link GeocodeResponseDTO}; không tìm thấy thì 404 {@code GEOCODING_NO_RESULT}.
   */
  GeocodeResponseDTO placeDetail(String placeId, String sessionToken);
}
