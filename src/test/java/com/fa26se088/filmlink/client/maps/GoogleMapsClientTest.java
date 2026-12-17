package com.fa26se088.filmlink.client.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fa26se088.filmlink.client.maps.MapsClient.AutocompleteQuery;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsPlace;
import com.fa26se088.filmlink.client.maps.MapsClientException.Reason;
import com.fa26se088.filmlink.config.GoogleMapsConfig;
import com.google.maps.GeoApiContext;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** DEL-GEO-01: {@link GoogleMapsClient} với server nội bộ, và chọn nhà cung cấp bằng cấu hình. */
class GoogleMapsClientTest {

  private static final String FAKE_KEY = "AIza-fake-key-for-test";

  private HttpServer server;
  private GeoApiContext context;
  private GoogleMapsClient client;
  private volatile String responseBody;

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(MapsTestConfig.class);

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    context =
        new GeoApiContext.Builder()
            .apiKey(FAKE_KEY)
            .baseUrlOverride("http://127.0.0.1:" + server.getAddress().getPort())
            .disableRetries()
            .build();
    client = new GoogleMapsClient(context, FAKE_KEY);
  }

  @AfterEach
  void tearDown() {
    context.shutdown();
    server.stop(0);
  }

  @Test
  @DisplayName("DEL-GEO-01 N-02 geocode và reverse của Google trả đúng model, đọc address_components")
  void geocodeAndReverse() {
    responseBody =
        """
        {"status": "OK", "results": [{
          "formatted_address": "Quận 1, Hồ Chí Minh", "place_id": "ChIJ1", "types": ["route"],
          "geometry": {"location": {"lat": 10.5, "lng": 106.5}, "location_type": "ROOFTOP"},
          "address_components": [
            {"long_name": "Bến Nghé", "short_name": "Bến Nghé", "types": ["sublocality_level_1"]},
            {"long_name": "Hồ Chí Minh", "short_name": "HCM", "types": ["administrative_area_level_1"]}]}]}
        """;
    MapsPlace expected =
        new MapsPlace(
            "Quận 1, Hồ Chí Minh", 10.5, 106.5, "ChIJ1", "Hồ Chí Minh", null, "Bến Nghé");

    assertThat(client.geocode("Quận 1")).contains(expected);
    assertThat(client.reverse(10.5, 106.5)).contains(expected);
  }

  @Test
  @DisplayName("DEL-GEO-01 Google ZERO_RESULTS trả rỗng")
  void zeroResults() {
    responseBody = "{\"status\": \"ZERO_RESULTS\", \"results\": []}";

    assertThat(client.geocode("A")).isEmpty();
  }

  @Test
  @DisplayName("DEL-GEO-01 Google REQUEST_DENIED là ACCESS_DENIED, OVER_QUERY_LIMIT là UPSTREAM_ERROR")
  void errorStatuses() {
    responseBody = "{\"status\": \"REQUEST_DENIED\", \"results\": [], \"error_message\": \"bad\"}";
    assertThat(catchThrowableOfType(MapsClientException.class, () -> client.geocode("A")).getReason())
        .isEqualTo(Reason.ACCESS_DENIED);

    responseBody = "{\"status\": \"OVER_QUERY_LIMIT\", \"results\": []}";
    assertThat(catchThrowableOfType(MapsClientException.class, () -> client.geocode("A")).getReason())
        .isEqualTo(Reason.UPSTREAM_ERROR);
  }

  @Test
  @DisplayName("N-01 N-02 Google không hỗ trợ autocomplete và place detail")
  void unsupportedOperations() {
    AutocompleteQuery query = new AutocompleteQuery("170 Tran", null, null, null);

    assertThat(
            catchThrowableOfType(MapsClientException.class, () -> client.autocomplete(query))
                .getReason())
        .isEqualTo(Reason.UNSUPPORTED);
    assertThat(
            catchThrowableOfType(MapsClientException.class, () -> client.placeDetail("p", null))
                .getReason())
        .isEqualTo(Reason.UNSUPPORTED);
  }

  @Test
  @DisplayName("DEL-GEO-01 không khai báo provider hoặc provider=goong: dùng Goong, không tạo GeoApiContext")
  void goongIsDefault() {
    runner.run(
        ctx -> {
          assertThat(ctx).getBean(MapsClient.class).isInstanceOf(GoongMapsClient.class);
          assertThat(ctx).doesNotHaveBean(GeoApiContext.class);
        });
    runner
        .withPropertyValues("filmlink.maps.provider=goong")
        .run(
            ctx -> {
              assertThat(ctx).getBean(MapsClient.class).isInstanceOf(GoongMapsClient.class);
              assertThat(ctx).doesNotHaveBean(GoogleMapsConfig.class);
            });
  }

  @Test
  @DisplayName("DEL-GEO-01 provider=google: dùng Google và tạo GeoApiContext")
  void googleWhenSelected() {
    runner
        .withPropertyValues("filmlink.maps.provider=google", "google.maps.api-key=" + FAKE_KEY)
        .run(
            ctx -> {
              assertThat(ctx).hasSingleBean(GeoApiContext.class);
              assertThat(ctx).getBean(MapsClient.class).isInstanceOf(GoogleMapsClient.class);
              assertThat(ctx.getBean(MapsClient.class).isConfigured()).isTrue();
            });
  }

  @Configuration
  @EnableConfigurationProperties(GoongProperties.class)
  @Import({GoongMapsClient.class, GoogleMapsClient.class, GoogleMapsConfig.class})
  static class MapsTestConfig {}
}
