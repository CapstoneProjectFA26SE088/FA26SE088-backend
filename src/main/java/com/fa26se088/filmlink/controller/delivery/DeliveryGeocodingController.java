package com.fa26se088.filmlink.controller.delivery;

import com.fa26se088.filmlink.dto.delivery.request.GeocodeRequestDTO;
import com.fa26se088.filmlink.dto.delivery.response.AddressSuggestionResponse;
import com.fa26se088.filmlink.dto.delivery.response.GeocodeResponseDTO;
import com.fa26se088.filmlink.service.delivery.GeocodingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * DEL-GEO-01: API Geocoding qua dịch vụ bản đồ (Goong), phục vụ giao nhận và định vị địa chỉ.
 *
 * <p>Cung cấp bốn chức năng:
 * <ul>
 *   <li><b>Forward Geocoding</b>: Chuyển địa chỉ văn bản thành tọa độ (vĩ độ, kinh độ).
 *   <li><b>Reverse Geocoding</b>: Chuyển tọa độ thành địa chỉ chuẩn hóa và Place ID.
 *   <li><b>Autocomplete</b> (N-01): Gợi ý địa chỉ khi người dùng gõ.
 *   <li><b>Place Detail</b> (N-02): Lấy địa chỉ và tọa độ của gợi ý đã chọn.
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/delivery/geocoding")
@RequiredArgsConstructor
@Tag(
    name = "Delivery Geocoding",
    description = "Tích hợp dịch vụ bản đồ (Goong) phục vụ gợi ý, xác thực và chuyển đổi tọa độ địa chỉ giao nhận")
public class DeliveryGeocodingController {

  private static final String SESSION_TOKEN_DESCRIPTION =
      "UUID do FE tạo khi người dùng bắt đầu gõ, dùng chung cho các lần gọi /autocomplete và lần gọi "
          + "/places/{placeId} của cùng một lượt chọn (nhà cung cấp tính tiền theo phiên). "
          + "Tối đa 100 ký tự, chỉ chữ, số và dấu gạch ngang.";

  private final GeocodingService geocodingService;

  /**
   * Forward Geocoding qua POST request body.
   *
   * @param request DTO chứa địa chỉ cần chuyển đổi
   * @return {@link ResponseEntity} chứa thông tin tọa độ và địa chỉ chuẩn hóa
   */
  @PostMapping("/forward")
  @Operation(
      summary = "Chuyển địa chỉ thành tọa độ (POST)",
      description =
          "Nhận chuỗi địa chỉ văn bản trong request body, gọi dịch vụ bản đồ (Goong) để lấy vĩ độ, kinh độ và Place ID.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Tìm thấy tọa độ thành công"),
    @ApiResponse(responseCode = "400", description = "Địa chỉ trống hoặc không hợp lệ"),
    @ApiResponse(responseCode = "404", description = "Không tìm thấy kết quả cho địa chỉ này"),
    @ApiResponse(responseCode = "502", description = "Lỗi kết nối đến dịch vụ bản đồ (Goong)"),
    @ApiResponse(responseCode = "503", description = "Dịch vụ bản đồ (Goong) chưa được cấu hình hoặc từ chối API key")
  })
  public ResponseEntity<GeocodeResponseDTO> geocodeAddressPost(
      @Valid @RequestBody GeocodeRequestDTO request) {
    log.info("[DeliveryGeocodingController] POST /forward address='{}'", request.getAddress());
    GeocodeResponseDTO response = geocodingService.geocodeAddress(request.getAddress());
    return ResponseEntity.ok(response);
  }

  /**
   * Forward Geocoding qua GET query parameter (tiện lợi khi gọi trực tiếp từ thanh tìm kiếm).
   *
   * @param address Chuỗi địa chỉ cần tra cứu
   * @return {@link ResponseEntity} chứa thông tin tọa độ và địa chỉ chuẩn hóa
   */
  @GetMapping("/forward")
  @Operation(
      summary = "Chuyển địa chỉ thành tọa độ (GET query)",
      description =
          "Nhận chuỗi địa chỉ qua query parameter 'address', trả về tọa độ và địa chỉ chuẩn hóa.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Tìm thấy tọa độ thành công"),
    @ApiResponse(responseCode = "400", description = "Tham số address trống"),
    @ApiResponse(responseCode = "404", description = "Không tìm thấy kết quả"),
    @ApiResponse(responseCode = "502", description = "Lỗi kết nối đến dịch vụ bản đồ (Goong)"),
    @ApiResponse(responseCode = "503", description = "Dịch vụ bản đồ (Goong) chưa được cấu hình hoặc từ chối API key")
  })
  public ResponseEntity<GeocodeResponseDTO> geocodeAddressGet(
      @Parameter(description = "Địa chỉ cần tìm kiếm", example = "170 Trần Duy Hưng, Cầu Giấy, Hà Nội")
          @RequestParam
          String address) {
    log.info("[DeliveryGeocodingController] GET /forward address='{}'", address);
    GeocodeResponseDTO response = geocodingService.geocodeAddress(address);
    return ResponseEntity.ok(response);
  }

  /**
   * Reverse Geocoding qua GET query parameters.
   *
   * @param lat Vĩ độ (latitude) [-90, 90]
   * @param lng Kinh độ (longitude) [-180, 180]
   * @return {@link ResponseEntity} chứa địa chỉ chuẩn hóa tương ứng với tọa độ
   */
  @GetMapping("/reverse")
  @Operation(
      summary = "Chuyển tọa độ thành địa chỉ chuẩn hóa (Reverse Geocoding)",
      description =
          "Nhận cặp tọa độ lat/lng, gọi dịch vụ bản đồ (Goong) để tìm địa chỉ thực tế và Place ID.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Tìm thấy địa chỉ thành công"),
    @ApiResponse(responseCode = "400", description = "Tọa độ ngoài phạm vi hợp lệ"),
    @ApiResponse(responseCode = "404", description = "Không tìm thấy địa chỉ cho tọa độ này"),
    @ApiResponse(responseCode = "502", description = "Lỗi kết nối đến dịch vụ bản đồ (Goong)"),
    @ApiResponse(responseCode = "503", description = "Dịch vụ bản đồ (Goong) chưa được cấu hình hoặc từ chối API key")
  })
  public ResponseEntity<GeocodeResponseDTO> reverseGeocode(
      @Parameter(description = "Vĩ độ (latitude)", example = "21.0083") @RequestParam double lat,
      @Parameter(description = "Kinh độ (longitude)", example = "105.8411") @RequestParam double lng) {
    log.info("[DeliveryGeocodingController] GET /reverse lat={}, lng={}", lat, lng);
    GeocodeResponseDTO response = geocodingService.reverseGeocode(lat, lng);
    return ResponseEntity.ok(response);
  }

  /** N-01: gợi ý địa chỉ khi gõ. Không log {@code input} vì là địa chỉ cá nhân đang gõ dở. */
  @GetMapping("/autocomplete")
  @Operation(
      summary = "Gợi ý địa chỉ khi gõ (autocomplete)",
      description =
          "Trả danh sách gợi ý từ dịch vụ bản đồ (Goong); không có gợi ý thì trả []. "
              + "FE chỉ gọi sau khi người dùng ngừng gõ khoảng 300 ms (debounce) và đã có từ 3 ký tự, "
              + "không gọi theo từng ký tự vì hạn mức dùng chung 1.000 request/ngày. "
              + "Gợi ý chưa có tọa độ: khi người dùng chọn, gọi tiếp /places/{placeId}.")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Danh sách gợi ý, có thể rỗng"),
    @ApiResponse(responseCode = "400", description = "Tham số không hợp lệ"),
    @ApiResponse(responseCode = "502", description = "Lỗi kết nối đến dịch vụ bản đồ (Goong)"),
    @ApiResponse(
        responseCode = "503",
        description = "Dịch vụ bản đồ chưa được cấu hình, từ chối API key hoặc không hỗ trợ gợi ý")
  })
  public ResponseEntity<List<AddressSuggestionResponse>> autocomplete(
      @Parameter(description = "Phần địa chỉ đã gõ, 3–200 ký tự", example = "170 Trần Duy")
          @RequestParam
          String input,
      @Parameter(description = SESSION_TOKEN_DESCRIPTION) @RequestParam(required = false)
          String sessionToken,
      @Parameter(
              description = "Vĩ độ để ưu tiên gợi ý gần người dùng, phải đi cùng lng",
              example = "21.0083")
          @RequestParam(required = false)
          Double lat,
      @Parameter(
              description = "Kinh độ để ưu tiên gợi ý gần người dùng, phải đi cùng lat",
              example = "105.8411")
          @RequestParam(required = false)
          Double lng,
      @Parameter(description = "Số gợi ý tối đa, 1–10") @RequestParam(defaultValue = "5")
          int limit) {
    return ResponseEntity.ok(geocodingService.autocomplete(input, sessionToken, lat, lng, limit));
  }

  /** N-02: chi tiết địa điểm theo {@code placeId}, tọa độ do server lấy từ dịch vụ bản đồ. */
  @GetMapping("/places/{placeId}")
  @Operation(
      summary = "Chi tiết địa điểm theo placeId",
      description =
          "Trả địa chỉ chuẩn hóa, tọa độ và tỉnh / quận / phường của gợi ý đã chọn. "
              + "Gửi cùng sessionToken đã dùng ở /autocomplete; chọn xong thì tạo token mới. "
              + "placeId phải được URL-encode (encodeURIComponent).")
  @ApiResponses({
    @ApiResponse(responseCode = "200", description = "Tìm thấy địa điểm"),
    @ApiResponse(responseCode = "400", description = "placeId hoặc sessionToken không hợp lệ"),
    @ApiResponse(responseCode = "404", description = "Không tìm thấy địa điểm"),
    @ApiResponse(responseCode = "502", description = "Lỗi kết nối đến dịch vụ bản đồ (Goong)"),
    @ApiResponse(
        responseCode = "503",
        description = "Dịch vụ bản đồ chưa được cấu hình, từ chối API key hoặc không hỗ trợ")
  })
  public ResponseEntity<GeocodeResponseDTO> placeDetail(
      @Parameter(description = "placeId lấy từ /autocomplete, tối đa 300 ký tự") @PathVariable
          String placeId,
      @Parameter(description = SESSION_TOKEN_DESCRIPTION) @RequestParam(required = false)
          String sessionToken) {
    return ResponseEntity.ok(geocodingService.placeDetail(placeId, sessionToken));
  }
}

