package com.fa26se088.filmlink.client.maps;

import com.fa26se088.filmlink.client.maps.MapsClientException.Reason;
import com.google.maps.GeoApiContext;
import com.google.maps.GeocodingApi;
import com.google.maps.GeocodingApiRequest;
import com.google.maps.errors.AccessNotConfiguredException;
import com.google.maps.errors.RequestDeniedException;
import com.google.maps.model.AddressComponent;
import com.google.maps.model.AddressComponentType;
import com.google.maps.model.GeocodingResult;
import com.google.maps.model.LatLng;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * DEL-GEO-01: {@link MapsClient} gọi Google Maps Geocoding API, bật bằng {@code
 * filmlink.maps.provider=google}. Chỉ có geocode và reverse; autocomplete và place detail báo không
 * hỗ trợ.
 */
@Component
@ConditionalOnProperty(name = "filmlink.maps.provider", havingValue = "google")
public class GoogleMapsClient implements MapsClient {

  private final GeoApiContext geoApiContext;
  private final String apiKey;

  public GoogleMapsClient(
      GeoApiContext geoApiContext, @Value("${google.maps.api-key:}") String apiKey) {
    this.geoApiContext = geoApiContext;
    this.apiKey = apiKey;
  }

  @Override
  public boolean isConfigured() {
    return apiKey != null && !apiKey.isBlank();
  }

  @Override
  public Optional<MapsPlace> geocode(String address) {
    return firstResult(GeocodingApi.geocode(geoApiContext, address));
  }

  @Override
  public Optional<MapsPlace> reverse(double latitude, double longitude) {
    return firstResult(
        GeocodingApi.reverseGeocode(geoApiContext, new LatLng(latitude, longitude)));
  }

  @Override
  public List<MapsSuggestion> autocomplete(AutocompleteQuery query) {
    throw unsupported("autocomplete");
  }

  @Override
  public Optional<MapsPlace> placeDetail(String placeId, String sessionToken) {
    throw unsupported("place detail");
  }

  private static Optional<MapsPlace> firstResult(GeocodingApiRequest request) {
    GeocodingResult[] results;
    try {
      results = request.await();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw failure(Reason.UPSTREAM_ERROR, ex);
    } catch (RequestDeniedException | AccessNotConfiguredException ex) {
      throw failure(Reason.ACCESS_DENIED, ex);
    } catch (Exception ex) {
      throw failure(Reason.UPSTREAM_ERROR, ex);
    }
    return results == null || results.length == 0
        ? Optional.empty()
        : Optional.of(toPlace(results[0]));
  }

  private static MapsPlace toPlace(GeocodingResult result) {
    String ward = component(result, AddressComponentType.ADMINISTRATIVE_AREA_LEVEL_3);
    return new MapsPlace(
        result.formattedAddress,
        result.geometry.location.lat,
        result.geometry.location.lng,
        result.placeId,
        component(result, AddressComponentType.ADMINISTRATIVE_AREA_LEVEL_1),
        component(result, AddressComponentType.ADMINISTRATIVE_AREA_LEVEL_2),
        ward == null ? component(result, AddressComponentType.SUBLOCALITY_LEVEL_1) : ward);
  }

  private static String component(GeocodingResult result, AddressComponentType type) {
    if (result.addressComponents == null) {
      return null;
    }
    for (AddressComponent item : result.addressComponents) {
      if (item.types != null && Arrays.asList(item.types).contains(type)) {
        return item.longName;
      }
    }
    return null;
  }

  private static MapsClientException failure(Reason reason, Exception ex) {
    return new MapsClientException(
        reason,
        "Google Geocoding failed: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
  }

  private static MapsClientException unsupported(String operation) {
    return new MapsClientException(
        Reason.UNSUPPORTED, "Google provider does not support " + operation);
  }
}
