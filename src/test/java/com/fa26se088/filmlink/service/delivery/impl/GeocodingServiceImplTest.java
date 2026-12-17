package com.fa26se088.filmlink.service.delivery.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.maps.MapsClient;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GeocodingServiceImplTest {

  @Mock private MapsClient mapsClient;

  private GeocodingServiceImpl service;

  @BeforeEach
  void setUp() {
    service = new GeocodingServiceImpl(mapsClient);
  }

  @Test
  @DisplayName("geocodeAddress ném GEOCODING_SERVICE_UNAVAILABLE khi chưa cấu hình API key")
  void geocodeAddress_missingApiKey_throws503() {
    when(mapsClient.isConfigured()).thenReturn(false);

    assertThatThrownBy(() -> service.geocodeAddress("170 Tran Duy Hung"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE));
  }

  @Test
  @DisplayName("geocodeAddress ném VALIDATION_ERROR khi địa chỉ rỗng")
  void geocodeAddress_blankAddress_throwsValidationError() {
    when(mapsClient.isConfigured()).thenReturn(true);

    assertThatThrownBy(() -> service.geocodeAddress("   "))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("reverseGeocode ném GEOCODING_SERVICE_UNAVAILABLE khi chưa cấu hình API key")
  void reverseGeocode_missingApiKey_throws503() {
    when(mapsClient.isConfigured()).thenReturn(false);

    assertThatThrownBy(() -> service.reverseGeocode(21.0, 105.0))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE));
  }

  @Test
  @DisplayName("reverseGeocode ném VALIDATION_ERROR khi vĩ độ ngoài phạm vi [-90, 90]")
  void reverseGeocode_invalidLatitude_throwsValidationError() {
    when(mapsClient.isConfigured()).thenReturn(true);

    assertThatThrownBy(() -> service.reverseGeocode(95.0, 105.0))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("reverseGeocode ném VALIDATION_ERROR khi kinh độ ngoài phạm vi [-180, 180]")
  void reverseGeocode_invalidLongitude_throwsValidationError() {
    when(mapsClient.isConfigured()).thenReturn(true);

    assertThatThrownBy(() -> service.reverseGeocode(21.0, 200.0))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }
}

