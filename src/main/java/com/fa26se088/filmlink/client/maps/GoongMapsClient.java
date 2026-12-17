package com.fa26se088.filmlink.client.maps;

import com.fa26se088.filmlink.client.maps.MapsClientException.Reason;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * N-01, N-02: {@link MapsClient} gọi Goong. Request và response theo định dạng Google, key truyền
 * bằng tham số {@code api_key}.
 *
 * <p>Không tự retry. URL chứa key nên không log URL; lỗi chỉ ghi đường dẫn, mã HTTP và {@code
 * status} của nhà cung cấp.
 */
@Component
@ConditionalOnProperty(
    name = "filmlink.maps.provider",
    havingValue = "goong",
    matchIfMissing = true)
public class GoongMapsClient implements MapsClient {

  // Đường dẫn các API của Goong: chỉ khai báo ở đây. Đổi bản v1 / v2 thì sửa 4 dòng này.
  static final String GEOCODE_PATH = "/Geocode";
  static final String REVERSE_PATH = "/Geocode";
  static final String AUTOCOMPLETE_PATH = "/Place/AutoComplete";
  static final String PLACE_DETAIL_PATH = "/Place/Detail";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final GoongProperties properties;
  private final RestClient restClient;

  @Autowired
  public GoongMapsClient(GoongProperties properties) {
    this(properties, RestClient.builder().requestFactory(requestFactory(properties)));
  }

  /** Cho test: builder đã gắn {@code MockRestServiceServer}. */
  GoongMapsClient(GoongProperties properties, RestClient.Builder builder) {
    this.properties = properties;
    this.restClient = builder.baseUrl(properties.baseUrl()).build();
  }

  private static SimpleClientHttpRequestFactory requestFactory(GoongProperties properties) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(properties.connectTimeout());
    factory.setReadTimeout(properties.readTimeout());
    return factory;
  }

  @Override
  public boolean isConfigured() {
    return properties.isConfigured();
  }

  @Override
  public Optional<MapsPlace> geocode(String address) {
    return firstResult(GEOCODE_PATH, Map.of("address", address));
  }

  @Override
  public Optional<MapsPlace> reverse(double latitude, double longitude) {
    return firstResult(REVERSE_PATH, Map.of("latlng", latitude + "," + longitude));
  }

  @Override
  public List<MapsSuggestion> autocomplete(AutocompleteQuery query) {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("input", query.input());
    putSessionToken(params, query.sessionToken());
    if (query.latitude() != null && query.longitude() != null) {
      params.put("location", query.latitude() + "," + query.longitude());
    }

    Optional<JsonNode> root = get(AUTOCOMPLETE_PATH, params);
    if (root.isEmpty()) {
      return List.of();
    }
    List<MapsSuggestion> suggestions = new ArrayList<>();
    for (JsonNode prediction : requireArray(root.get(), "predictions", AUTOCOMPLETE_PATH)) {
      String placeId = text(prediction.path("place_id"));
      String description = text(prediction.path("description"));
      // Thiếu placeId thì FE không lấy được chi tiết, gợi ý vô dụng.
      if (placeId == null || description == null) {
        continue;
      }
      JsonNode formatting = prediction.path("structured_formatting");
      String mainText = text(formatting.path("main_text"));
      suggestions.add(
          new MapsSuggestion(
              placeId,
              description,
              mainText == null ? description : mainText,
              text(formatting.path("secondary_text"))));
    }
    return suggestions;
  }

  @Override
  public Optional<MapsPlace> placeDetail(String placeId, String sessionToken) {
    Map<String, String> params = new LinkedHashMap<>();
    params.put("place_id", placeId);
    putSessionToken(params, sessionToken);

    Optional<JsonNode> root = get(PLACE_DETAIL_PATH, params);
    if (root.isEmpty()) {
      return Optional.empty();
    }
    JsonNode result = root.get().path("result");
    if (result.isNull() || (result.isObject() && result.isEmpty())) {
      return Optional.empty();
    }
    return Optional.of(toPlace(result, placeId, PLACE_DETAIL_PATH));
  }

  private Optional<MapsPlace> firstResult(String path, Map<String, String> params) {
    Optional<JsonNode> root = get(path, params);
    if (root.isEmpty()) {
      return Optional.empty();
    }
    JsonNode results = requireArray(root.get(), "results", path);
    return results.isEmpty()
        ? Optional.empty()
        : Optional.of(toPlace(results.get(0), null, path));
  }

  /** Gọi GET, trả body đã parse; {@code ZERO_RESULTS} / {@code NOT_FOUND} trả rỗng. */
  private Optional<JsonNode> get(String path, Map<String, String> params) {
    RawResponse response;
    try {
      response =
          restClient
              .get()
              .uri(
                  uri -> {
                    uri.path(path);
                    // Giá trị đi qua biến template để được encode đầy đủ (dấu, "&", "+", "{"…).
                    params.keySet().forEach(name -> uri.queryParam(name, "{" + name + "}"));
                    uri.queryParam("api_key", "{api_key}");
                    Map<String, Object> variables = new LinkedHashMap<>(params);
                    variables.put("api_key", properties.apiKey().strip());
                    return uri.build(variables);
                  })
              .exchange(
                  (request, httpResponse) ->
                      new RawResponse(
                          httpResponse.getStatusCode().value(),
                          httpResponse.getBody().readAllBytes()));
    } catch (RestClientException | IllegalArgumentException ex) {
      throw new MapsClientException(
          Reason.UPSTREAM_ERROR,
          "Goong " + path + " failed: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
    }

    int httpStatus = response.httpStatus();
    if (httpStatus == 401 || httpStatus == 403) {
      throw new MapsClientException(
          Reason.ACCESS_DENIED, "Goong " + path + " returned HTTP " + httpStatus);
    }
    JsonNode root = parse(response.body());
    String status = root == null ? null : text(root.path("status"));
    if ("REQUEST_DENIED".equals(status)) {
      throw new MapsClientException(Reason.ACCESS_DENIED, "Goong " + path + " returned " + status);
    }
    if ("ZERO_RESULTS".equals(status) || "NOT_FOUND".equals(status)) {
      return Optional.empty();
    }
    boolean success = httpStatus >= 200 && httpStatus < 300;
    if (!success || root == null || (status != null && !"OK".equals(status))) {
      throw new MapsClientException(
          Reason.UPSTREAM_ERROR,
          "Goong "
              + path
              + " returned HTTP "
              + httpStatus
              + ", status="
              + (root == null ? "<unreadable body>" : status));
    }
    return Optional.of(root);
  }

  /** Body không phải JSON thì trả {@code null}. */
  private static JsonNode parse(byte[] body) {
    try {
      return JSON.readTree(body);
    } catch (JacksonException ex) {
      return null;
    }
  }

  private static JsonNode requireArray(JsonNode root, String field, String path) {
    JsonNode array = root.path(field);
    if (!array.isArray()) {
      throw new MapsClientException(
          Reason.UPSTREAM_ERROR, "Goong " + path + " response has no array '" + field + "'");
    }
    return array;
  }

  private static MapsPlace toPlace(JsonNode node, String fallbackPlaceId, String path) {
    JsonNode location = node.path("geometry").path("location");
    if (!location.path("lat").isNumber() || !location.path("lng").isNumber()) {
      throw new MapsClientException(
          Reason.UPSTREAM_ERROR, "Goong " + path + " response has no geometry.location");
    }
    JsonNode compound = node.path("compound");
    JsonNode components = node.path("address_components");
    String placeId = text(node.path("place_id"));
    return new MapsPlace(
        text(node.path("formatted_address")),
        location.path("lat").doubleValue(),
        location.path("lng").doubleValue(),
        placeId == null ? fallbackPlaceId : placeId,
        firstNonNull(
            text(compound.path("province")), component(components, "administrative_area_level_1")),
        firstNonNull(
            text(compound.path("district")), component(components, "administrative_area_level_2")),
        firstNonNull(
            text(compound.path("commune")),
            text(compound.path("ward")),
            component(components, "administrative_area_level_3"),
            component(components, "sublocality_level_1")));
  }

  /** {@code long_name} của thành phần địa chỉ có {@code types} chứa {@code type}. */
  private static String component(JsonNode components, String type) {
    for (JsonNode item : components) {
      for (JsonNode itemType : item.path("types")) {
        if (type.equals(text(itemType))) {
          return text(item.path("long_name"));
        }
      }
    }
    return null;
  }

  private static String firstNonNull(String... values) {
    for (String value : values) {
      if (value != null) {
        return value;
      }
    }
    return null;
  }

  private static void putSessionToken(Map<String, String> params, String sessionToken) {
    if (sessionToken != null) {
      params.put("sessiontoken", sessionToken);
    }
  }

  private static String text(JsonNode node) {
    return node.isString() && !node.stringValue().isBlank() ? node.stringValue().strip() : null;
  }

  private record RawResponse(int httpStatus, byte[] body) {}
}
