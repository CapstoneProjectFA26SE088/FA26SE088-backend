package com.fa26se088.filmlink.controller.delivery;

import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.dto.delivery.request.GeocodeRequestDTO;
import com.fa26se088.filmlink.dto.delivery.response.AddressSuggestionResponse;
import com.fa26se088.filmlink.dto.delivery.response.GeocodeResponseDTO;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler;
import com.fa26se088.filmlink.service.delivery.GeocodingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class DeliveryGeocodingControllerTest {

  private MockMvc mockMvc;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Mock private GeocodingService geocodingService;

  @BeforeEach
  void setUp() {
    DeliveryGeocodingController controller = new DeliveryGeocodingController(geocodingService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
  }

  private GeocodeResponseDTO sampleResponse() {
    return GeocodeResponseDTO.builder()
        .formattedAddress("170 Trần Duy Hưng, Trung Hoà, Cầu Giấy, Hà Nội, Việt Nam")
        .latitude(21.0083)
        .longitude(105.8411)
        .placeId("ChIJ123456789")
        .build();
  }

  @Test
  @DisplayName("POST /api/v1/delivery/geocoding/forward thành công trả 200 và tọa độ")
  void geocodeAddressPost_success_returns200() throws Exception {
    when(geocodingService.geocodeAddress("170 Trần Duy Hưng")).thenReturn(sampleResponse());

    GeocodeRequestDTO request = new GeocodeRequestDTO("170 Trần Duy Hưng");

    mockMvc
        .perform(
            post("/api/v1/delivery/geocoding/forward")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(21.0083))
        .andExpect(jsonPath("$.longitude").value(105.8411))
        .andExpect(jsonPath("$.placeId").value("ChIJ123456789"))
        .andExpect(jsonPath("$.formattedAddress").value("170 Trần Duy Hưng, Trung Hoà, Cầu Giấy, Hà Nội, Việt Nam"));
  }

  @Test
  @DisplayName("POST /api/v1/delivery/geocoding/forward địa chỉ rỗng trả 400 Bad Request")
  void geocodeAddressPost_blankAddress_returns400() throws Exception {
    GeocodeRequestDTO request = new GeocodeRequestDTO("");

    mockMvc
        .perform(
            post("/api/v1/delivery/geocoding/forward")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("GET /api/v1/delivery/geocoding/forward thành công trả 200")
  void geocodeAddressGet_success_returns200() throws Exception {
    when(geocodingService.geocodeAddress("170 Trần Duy Hưng")).thenReturn(sampleResponse());

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/forward").param("address", "170 Trần Duy Hưng"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(21.0083))
        .andExpect(jsonPath("$.placeId").value("ChIJ123456789"));
  }

  @Test
  @DisplayName("GET /api/v1/delivery/geocoding/reverse thành công trả 200 và địa chỉ")
  void reverseGeocode_success_returns200() throws Exception {
    when(geocodingService.reverseGeocode(21.0083, 105.8411)).thenReturn(sampleResponse());

    mockMvc
        .perform(
            get("/api/v1/delivery/geocoding/reverse")
                .param("lat", "21.0083")
                .param("lng", "105.8411"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.formattedAddress").value("170 Trần Duy Hưng, Trung Hoà, Cầu Giấy, Hà Nội, Việt Nam"))
        .andExpect(jsonPath("$.placeId").value("ChIJ123456789"));
  }

  @Test
  @DisplayName("Không tìm thấy kết quả trả 404 GEOCODING_NO_RESULT")
  void geocodeAddress_noResult_returns404() throws Exception {
    when(geocodingService.geocodeAddress(anyString()))
        .thenThrow(new BusinessException(ErrorCode.GEOCODING_NO_RESULT, "Không tìm thấy kết quả"));

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/forward").param("address", "DiaChiKhongTonTai9999"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("GEOCODING_NO_RESULT"));
  }

  @Test
  @DisplayName("API key chưa cấu hình trả 503 GEOCODING_SERVICE_UNAVAILABLE")
  void geocodeAddress_missingApiKey_returns503() throws Exception {
    when(geocodingService.geocodeAddress(anyString()))
        .thenThrow(
            new BusinessException(
                ErrorCode.GEOCODING_SERVICE_UNAVAILABLE, "Dịch vụ Geocoding chưa được cấu hình"));

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/forward").param("address", "Hanoi"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.errorCode").value("GEOCODING_SERVICE_UNAVAILABLE"));
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 response cũ có thêm province, district, ward và giữ nguyên trường cũ")
  void geocodeAddress_responseHasStructuredAddressFields() throws Exception {
    when(geocodingService.geocodeAddress("Hanoi")).thenReturn(sampleResponse());

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/forward").param("address", "Hanoi"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "formattedAddress": "170 Trần Duy Hưng, Trung Hoà, Cầu Giấy, Hà Nội, Việt Nam",
                      "latitude": 21.0083,
                      "longitude": 105.8411,
                      "placeId": "ChIJ123456789",
                      "province": null,
                      "district": null,
                      "ward": null
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("N-01 GET /autocomplete trả danh sách gợi ý đúng JSON")
  void autocomplete_success_returns200() throws Exception {
    when(geocodingService.autocomplete("170 Trần Duy", "abc-123", 21.0083, 105.8411, 3))
        .thenReturn(
            List.of(
                new AddressSuggestionResponse(
                    "goong-place-1",
                    "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
                    "170 Trần Duy Hưng",
                    "Yên Hòa, Hà Nội")));

    mockMvc
        .perform(
            get("/api/v1/delivery/geocoding/autocomplete")
                .param("input", "170 Trần Duy")
                .param("sessionToken", "abc-123")
                .param("lat", "21.0083")
                .param("lng", "105.8411")
                .param("limit", "3"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    [
                      {
                        "placeId": "goong-place-1",
                        "description": "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
                        "mainText": "170 Trần Duy Hưng",
                        "secondaryText": "Yên Hòa, Hà Nội"
                      }
                    ]
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("N-01 GET /autocomplete chỉ có input: limit mặc định 5, không có gợi ý trả []")
  void autocomplete_defaults_returnsEmptyArray() throws Exception {
    when(geocodingService.autocomplete("170 Trần", null, null, null, 5)).thenReturn(List.of());

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/autocomplete").param("input", "170 Trần"))
        .andExpect(status().isOk())
        .andExpect(content().json("[]", JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("N-01 GET /autocomplete thiếu input hoặc lat không phải số trả 400")
  void autocomplete_badParams_returns400() throws Exception {
    mockMvc
        .perform(get("/api/v1/delivery/geocoding/autocomplete"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    mockMvc
        .perform(
            get("/api/v1/delivery/geocoding/autocomplete")
                .param("input", "170 Trần")
                .param("lat", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    verifyNoInteractions(geocodingService);
  }

  @Test
  @DisplayName("N-02 GET /places/{placeId} trả địa chỉ và toạ độ đúng JSON, placeId có ký tự đặc biệt")
  void placeDetail_success_returns200() throws Exception {
    String placeId = "abc_-.D8=";
    when(geocodingService.placeDetail(placeId, "abc-123"))
        .thenReturn(
            new GeocodeResponseDTO(
                "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
                21.0083,
                105.8411,
                placeId,
                "Hà Nội",
                null,
                "Yên Hòa"));

    mockMvc
        .perform(
            get("/api/v1/delivery/geocoding/places/{placeId}", placeId)
                .param("sessionToken", "abc-123"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    """
                    {
                      "formattedAddress": "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
                      "latitude": 21.0083,
                      "longitude": 105.8411,
                      "placeId": "abc_-.D8=",
                      "province": "Hà Nội",
                      "district": null,
                      "ward": "Yên Hòa"
                    }
                    """,
                    JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("N-02 GET /places/{placeId} không tìm thấy trả 404 GEOCODING_NO_RESULT")
  void placeDetail_notFound_returns404() throws Exception {
    when(geocodingService.placeDetail("missing", null))
        .thenThrow(new BusinessException(ErrorCode.GEOCODING_NO_RESULT, "Không tìm thấy"));

    mockMvc
        .perform(get("/api/v1/delivery/geocoding/places/missing"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("GEOCODING_NO_RESULT"));
  }
}
