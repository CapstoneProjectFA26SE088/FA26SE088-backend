package com.fa26se088.filmlink.service.delivery.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.maps.GoogleMapsClient;
import com.fa26se088.filmlink.client.maps.GoongMapsClient;
import com.fa26se088.filmlink.client.maps.GoongProperties;
import com.fa26se088.filmlink.client.maps.MapsClient;
import com.fa26se088.filmlink.client.maps.MapsClient.AutocompleteQuery;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsPlace;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsSuggestion;
import com.fa26se088.filmlink.dto.delivery.response.AddressSuggestionResponse;
import com.fa26se088.filmlink.dto.delivery.response.GeocodeResponseDTO;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.google.maps.GeoApiContext;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** N-01, N-02: gợi ý địa chỉ và chi tiết theo placeId ở {@link GeocodingServiceImpl}. */
class GeocodingAutocompleteServiceTest {

  private static final String INPUT = "170 Trần";

  private MapsClient mapsClient;
  private GeocodingServiceImpl service;

  @BeforeEach
  void setUp() {
    mapsClient = mock(MapsClient.class);
    when(mapsClient.isConfigured()).thenReturn(true);
    service = new GeocodingServiceImpl(mapsClient);
  }

  private static void assertError(ErrorCode expected, ThrowingCallable action) {
    assertThatThrownBy(action)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
  }

  private void assertInvalidAutocomplete(
      String input, String token, Double lat, Double lng, int limit) {
    assertError(
        ErrorCode.VALIDATION_ERROR, () -> service.autocomplete(input, token, lat, lng, limit));
    verify(mapsClient, never()).autocomplete(any());
  }

  @Test
  @DisplayName("N-01 input cắt khoảng trắng rồi gửi kèm sessionToken, toạ độ; kết quả cắt theo limit")
  void autocomplete_success() {
    List<MapsSuggestion> suggestions =
        IntStream.range(0, 8).mapToObj(i -> new MapsSuggestion("p" + i, "d" + i, "m", "s")).toList();
    when(mapsClient.autocomplete(new AutocompleteQuery(INPUT, "abc-123", 21.0, 105.0)))
        .thenReturn(suggestions);

    assertThat(service.autocomplete("  " + INPUT + "  ", "abc-123", 21.0, 105.0, 2))
        .containsExactly(
            new AddressSuggestionResponse("p0", "d0", "m", "s"),
            new AddressSuggestionResponse("p1", "d1", "m", "s"));
  }

  @Test
  @DisplayName("N-01 không có gợi ý trả danh sách rỗng, không ném 404")
  void autocomplete_noSuggestion() {
    when(mapsClient.autocomplete(any())).thenReturn(List.of());

    assertThat(service.autocomplete(INPUT, null, null, null, 5)).isEmpty();
  }

  @ParameterizedTest(name = "{0} ký tự")
  @ValueSource(ints = {0, 2, 201})
  @DisplayName("N-01 input ngắn hơn 3 hoặc dài hơn 200 ký tự trả 400")
  void autocomplete_invalidInputLength(int length) {
    assertInvalidAutocomplete(" " + "a".repeat(length) + " ", null, null, null, 5);
  }

  @ParameterizedTest(name = "{0} ký tự")
  @ValueSource(ints = {3, 200})
  @DisplayName("N-01 input đúng 3 và đúng 200 ký tự hợp lệ")
  void autocomplete_inputLengthBoundary(int length) {
    String input = "a".repeat(length);

    service.autocomplete(input, null, null, null, 5);

    verify(mapsClient).autocomplete(new AutocompleteQuery(input, null, null, null));
  }

  @Test
  @DisplayName("N-01 N-02 sessionToken có ký tự lạ hoặc quá 100 ký tự trả 400")
  void invalidSessionToken() {
    assertInvalidAutocomplete(INPUT, "abc_123", null, null, 5);
    assertInvalidAutocomplete(INPUT, "a&api_key=x", null, null, 5);
    assertInvalidAutocomplete(INPUT, "a".repeat(101), null, null, 5);
    assertError(ErrorCode.VALIDATION_ERROR, () -> service.placeDetail("p", "abc 123"));
  }

  @Test
  @DisplayName("N-01 chỉ có lat hoặc chỉ có lng, hoặc toạ độ ngoài phạm vi trả 400")
  void autocomplete_invalidLocation() {
    assertInvalidAutocomplete(INPUT, null, 21.0, null, 5);
    assertInvalidAutocomplete(INPUT, null, null, 105.0, 5);
    assertInvalidAutocomplete(INPUT, null, 91.0, 105.0, 5);
    assertInvalidAutocomplete(INPUT, null, 21.0, 181.0, 5);
    assertInvalidAutocomplete(INPUT, null, Double.NaN, 105.0, 5);
  }

  @ParameterizedTest(name = "limit = {0}")
  @ValueSource(ints = {0, 11})
  @DisplayName("N-01 limit ngoài 1–10 trả 400")
  void autocomplete_invalidLimit(int limit) {
    assertInvalidAutocomplete(INPUT, null, null, null, limit);
  }

  @Test
  @DisplayName("N-02 placeDetail trả địa chỉ, toạ độ và tỉnh / quận / phường từ dịch vụ bản đồ")
  void placeDetail_success() {
    when(mapsClient.placeDetail("p1", "abc-123"))
        .thenReturn(
            Optional.of(new MapsPlace("170 THĐ", 21.0, 105.0, "p1", "Hà Nội", null, "Yên Hòa")));

    assertThat(service.placeDetail("p1", "abc-123"))
        .isEqualTo(new GeocodeResponseDTO("170 THĐ", 21.0, 105.0, "p1", "Hà Nội", null, "Yên Hòa"));
  }

  @Test
  @DisplayName("N-02 placeId rỗng hoặc dài quá 300 ký tự trả 400, đúng 300 ký tự thì không tìm thấy trả 404")
  void placeDetail_invalidOrUnknown() {
    String longest = "p".repeat(300);
    when(mapsClient.placeDetail(longest, null)).thenReturn(Optional.empty());

    assertError(ErrorCode.VALIDATION_ERROR, () -> service.placeDetail("  ", null));
    assertError(ErrorCode.VALIDATION_ERROR, () -> service.placeDetail(longest + "p", null));
    assertError(ErrorCode.GEOCODING_NO_RESULT, () -> service.placeDetail(longest, null));
  }

  @Test
  @DisplayName("DEL-GEO-01 geocode và reverse không có kết quả trả 404")
  void geocodeAndReverse_noResult() {
    when(mapsClient.geocode("A")).thenReturn(Optional.empty());
    when(mapsClient.reverse(21.0, 105.0)).thenReturn(Optional.empty());

    assertError(ErrorCode.GEOCODING_NO_RESULT, () -> service.geocodeAddress(" A "));
    assertError(ErrorCode.GEOCODING_NO_RESULT, () -> service.reverseGeocode(21.0, 105.0));
  }

  @Test
  @DisplayName("N-01 N-02 provider google gọi autocomplete hoặc placeDetail trả 503 đúng câu báo")
  void googleProvider_unsupported() {
    GeocodingServiceImpl google =
        new GeocodingServiceImpl(new GoogleMapsClient(mock(GeoApiContext.class), "fake-key"));

    for (ThrowingCallable action :
        List.<ThrowingCallable>of(
            () -> google.autocomplete(INPUT, null, null, null, 5),
            () -> google.placeDetail("p1", null))) {
      BusinessException ex = catchThrowableOfType(BusinessException.class, action);
      assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE);
      assertThat(ex).hasMessage("Nhà cung cấp bản đồ hiện tại không hỗ trợ chức năng này");
    }
  }

  @ParameterizedTest(name = "key = [{0}]")
  @CsvSource({"''", "'   '"})
  @DisplayName("N-01 N-02 DEL-GEO-01 thiếu GOONG_API_KEY trả 503 cho cả 4 chức năng")
  void missingGoongKey_returns503(String key) {
    GeocodingServiceImpl goong =
        new GeocodingServiceImpl(
            new GoongMapsClient(new GoongProperties(key, "https://goong.test", null, null)));

    assertError(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE, () -> goong.geocodeAddress("A"));
    assertError(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE, () -> goong.reverseGeocode(21, 105));
    assertError(
        ErrorCode.GEOCODING_SERVICE_UNAVAILABLE,
        () -> goong.autocomplete(INPUT, null, null, null, 5));
    assertError(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE, () -> goong.placeDetail("p1", null));
  }
}
