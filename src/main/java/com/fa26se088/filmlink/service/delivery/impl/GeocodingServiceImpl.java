package com.fa26se088.filmlink.service.delivery.impl;

import com.fa26se088.filmlink.client.maps.MapsClient;
import com.fa26se088.filmlink.client.maps.MapsClient.AutocompleteQuery;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsPlace;
import com.fa26se088.filmlink.client.maps.MapsClientException;
import com.fa26se088.filmlink.dto.delivery.response.AddressSuggestionResponse;
import com.fa26se088.filmlink.dto.delivery.response.GeocodeResponseDTO;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.delivery.GeocodingService;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * DEL-GEO-01, N-01, N-02: Triển khai {@link GeocodingService} qua {@link MapsClient}.
 *
 * <p>Quy tắc xử lý lỗi (bám kiến trúc R5 — validation / business rule tại service layer):
 * <ul>
 *   <li>API key rỗng, key bị từ chối, nhà cung cấp không hỗ trợ → {@link
 *       ErrorCode#GEOCODING_SERVICE_UNAVAILABLE} (503).
 *   <li>Không có kết quả → {@link ErrorCode#GEOCODING_NO_RESULT} (404), riêng gợi ý địa chỉ trả
 *       danh sách rỗng.
 *   <li>Lỗi mạng / timeout / quota → {@link ErrorCode#GEOCODING_API_ERROR} (502).
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeocodingServiceImpl implements GeocodingService {

  private static final int MIN_INPUT_LENGTH = 3;
  private static final int MAX_INPUT_LENGTH = 200;
  private static final int MAX_SUGGESTIONS = 10;
  private static final int MAX_PLACE_ID_LENGTH = 300;
  private static final Pattern SESSION_TOKEN = Pattern.compile("[A-Za-z0-9-]{1,100}");

  private final MapsClient mapsClient;

  /** {@inheritDoc} */
  @Override
  public GeocodeResponseDTO geocodeAddress(String address) {
    guardApiKey();

    if (address == null || address.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Địa chỉ không được để trống.");
    }

    log.debug("[Geocoding] Forward geocode: address='{}'", address);

    MapsPlace best =
        call("forward", () -> mapsClient.geocode(address.strip()))
            .orElseThrow(
                () -> {
                  log.warn("[Geocoding] Không tìm thấy kết quả cho địa chỉ: '{}'", address);
                  return new BusinessException(
                      ErrorCode.GEOCODING_NO_RESULT,
                      "Không tìm thấy tọa độ cho địa chỉ: " + address);
                });
    log.info(
        "[Geocoding] Forward geocode OK: '{}' → ({}, {}), placeId={}",
        address,
        best.latitude(),
        best.longitude(),
        best.placeId());
    return toResponse(best);
  }

  /** {@inheritDoc} */
  @Override
  public GeocodeResponseDTO reverseGeocode(double lat, double lng) {
    guardApiKey();
    guardLatLng(lat, lng);

    log.debug("[Geocoding] Reverse geocode: lat={}, lng={}", lat, lng);

    MapsPlace best =
        call("reverse", () -> mapsClient.reverse(lat, lng))
            .orElseThrow(
                () -> {
                  log.warn("[Geocoding] Không tìm thấy địa chỉ cho tọa độ ({}, {})", lat, lng);
                  return new BusinessException(
                      ErrorCode.GEOCODING_NO_RESULT,
                      String.format("Không tìm thấy địa chỉ cho tọa độ (%.6f, %.6f).", lat, lng));
                });
    log.info(
        "[Geocoding] Reverse geocode OK: ({}, {}) → '{}', placeId={}",
        lat,
        lng,
        best.formattedAddress(),
        best.placeId());
    return toResponse(best);
  }

  /** {@inheritDoc} */
  @Override
  public List<AddressSuggestionResponse> autocomplete(
      String input, String sessionToken, Double lat, Double lng, int limit) {
    guardApiKey();

    String keyword = input == null ? "" : input.strip();
    if (keyword.length() < MIN_INPUT_LENGTH || keyword.length() > MAX_INPUT_LENGTH) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Nội dung tìm địa chỉ phải từ "
              + MIN_INPUT_LENGTH
              + " đến "
              + MAX_INPUT_LENGTH
              + " ký tự.");
    }
    String token = normalizeSessionToken(sessionToken);
    if ((lat == null) != (lng == null)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Vĩ độ (lat) và kinh độ (lng) phải đi cùng nhau.");
    }
    if (lat != null) {
      if (lat.isNaN() || lng.isNaN()) {
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Tọa độ không hợp lệ.");
      }
      guardLatLng(lat, lng);
    }
    if (limit < 1 || limit > MAX_SUGGESTIONS) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Số gợi ý (limit) phải từ 1 đến " + MAX_SUGGESTIONS + ".");
    }

    AutocompleteQuery query = new AutocompleteQuery(keyword, token, lat, lng);
    return call("autocomplete", () -> mapsClient.autocomplete(query)).stream()
        .limit(limit)
        .map(
            item ->
                new AddressSuggestionResponse(
                    item.placeId(), item.description(), item.mainText(), item.secondaryText()))
        .toList();
  }

  /** {@inheritDoc} */
  @Override
  public GeocodeResponseDTO placeDetail(String placeId, String sessionToken) {
    guardApiKey();

    String id = placeId == null ? "" : placeId.strip();
    if (id.isEmpty() || id.length() > MAX_PLACE_ID_LENGTH) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "placeId không được để trống và tối đa " + MAX_PLACE_ID_LENGTH + " ký tự.");
    }
    String token = normalizeSessionToken(sessionToken);

    return call("place detail", () -> mapsClient.placeDetail(id, token))
        .map(GeocodingServiceImpl::toResponse)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.GEOCODING_NO_RESULT, "Không tìm thấy địa điểm đã chọn."));
  }

  /** Gọi nhà cung cấp, ánh xạ {@link MapsClientException} (message đã che key) sang mã lỗi. */
  private static <T> T call(String operation, Supplier<T> action) {
    try {
      return action.get();
    } catch (MapsClientException ex) {
      throw toBusinessException(operation, ex);
    }
  }

  private static BusinessException toBusinessException(String operation, MapsClientException ex) {
    return switch (ex.getReason()) {
      case ACCESS_DENIED -> {
        log.warn("[Geocoding] Dịch vụ bản đồ từ chối API key ({}): {}", operation, ex.getMessage());
        yield new BusinessException(
            ErrorCode.GEOCODING_SERVICE_UNAVAILABLE,
            "Dịch vụ Geocoding tạm thời không khả dụng. Liên hệ quản trị viên.");
      }
      case UNSUPPORTED -> {
        log.warn("[Geocoding] Chức năng không được hỗ trợ ({}): {}", operation, ex.getMessage());
        yield new BusinessException(
            ErrorCode.GEOCODING_SERVICE_UNAVAILABLE,
            "Nhà cung cấp bản đồ hiện tại không hỗ trợ chức năng này");
      }
      case UPSTREAM_ERROR -> {
        log.error("[Geocoding] Lỗi khi gọi dịch vụ bản đồ ({}): {}", operation, ex.getMessage());
        yield new BusinessException(
            ErrorCode.GEOCODING_API_ERROR,
            "Không thể kết nối đến dịch vụ Geocoding. Vui lòng thử lại sau.");
      }
    };
  }

  private static GeocodeResponseDTO toResponse(MapsPlace place) {
    return GeocodeResponseDTO.builder()
        .formattedAddress(place.formattedAddress())
        .latitude(place.latitude())
        .longitude(place.longitude())
        .placeId(place.placeId())
        .province(place.province())
        .district(place.district())
        .ward(place.ward())
        .build();
  }

  /** Để trống coi như không gửi; sai định dạng thì 400. */
  private static String normalizeSessionToken(String sessionToken) {
    if (sessionToken == null || sessionToken.isBlank()) {
      return null;
    }
    if (!SESSION_TOKEN.matcher(sessionToken).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "sessionToken tối đa 100 ký tự, chỉ gồm chữ, số và dấu gạch ngang.");
    }
    return sessionToken;
  }

  /** Kiểm tra API key đã được cấu hình; nếu chưa thì ném 503 ngay, không gọi nhà cung cấp. */
  private void guardApiKey() {
    if (!mapsClient.isConfigured()) {
      throw new BusinessException(
          ErrorCode.GEOCODING_SERVICE_UNAVAILABLE,
          "Dịch vụ Geocoding chưa được cấu hình. Liên hệ quản trị viên.");
    }
  }

  /** Kiểm tra phạm vi lat/lng hợp lệ theo tiêu chuẩn WGS-84. */
  private static void guardLatLng(double lat, double lng) {
    if (lat < -90 || lat > 90) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Vĩ độ (lat) phải nằm trong khoảng [-90, 90]. Giá trị nhận: " + lat);
    }
    if (lng < -180 || lng > 180) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Kinh độ (lng) phải nằm trong khoảng [-180, 180]. Giá trị nhận: " + lng);
    }
  }
}
