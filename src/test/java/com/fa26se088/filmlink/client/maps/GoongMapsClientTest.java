package com.fa26se088.filmlink.client.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fa26se088.filmlink.client.maps.MapsClient.AutocompleteQuery;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsPlace;
import com.fa26se088.filmlink.client.maps.MapsClient.MapsSuggestion;
import com.fa26se088.filmlink.client.maps.MapsClientException.Reason;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.service.delivery.impl.GeocodingServiceImpl;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** N-01, N-02 (DEL-GEO-01): {@link GoongMapsClient} với server giả, không gọi Goong thật. */
class GoongMapsClientTest {

  private static final String BASE_URL = "https://goong.test";
  private static final String FAKE_KEY = "fake-key-for-test";
  private static final AutocompleteQuery SIMPLE_QUERY =
      new AutocompleteQuery("170 Tran", null, null, null);

  private static final String PLACE =
      """
      {
        "formatted_address": "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
        "geometry": {"location": {"lat": 21.0083, "lng": 105.8411}},
        "place_id": "goong-place-1",
        "compound": {"district": "", "commune": "Yên Hòa", "province": "Hà Nội"}
      }
      """;

  private MockRestServiceServer server;
  private GoongMapsClient client;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    client = new GoongMapsClient(properties(BASE_URL, Duration.ofSeconds(1)), builder);
  }

  private static GoongProperties properties(String baseUrl, Duration readTimeout) {
    return new GoongProperties(FAKE_KEY, baseUrl, Duration.ofSeconds(1), readTimeout);
  }

  private void respondJson(String path, String body) {
    server
        .expect(requestTo(Matchers.startsWith(BASE_URL + path + "?")))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 geocode gửi address và api_key, đọc được compound")
  void geocode_readsCompound() {
    server
        .expect(requestTo(Matchers.startsWith(BASE_URL + GoongMapsClient.GEOCODE_PATH + "?")))
        .andExpect(method(HttpMethod.GET))
        .andExpect(queryParam("api_key", FAKE_KEY))
        .andExpect(
            request ->
                assertThat(
                        URLDecoder.decode(request.getURI().getRawQuery(), StandardCharsets.UTF_8))
                    .contains("address=170 Trần Duy Hưng & {x}+1"))
        // "&", "+" phải được encode, không tách thành tham số khác.
        .andExpect(
            request -> assertThat(request.getURI().getRawQuery()).contains("%26", "%2B", "%7B"))
        .andRespond(
            withSuccess(
                "{\"results\": [" + PLACE + "], \"status\": \"OK\"}", MediaType.APPLICATION_JSON));

    assertThat(client.geocode("170 Trần Duy Hưng & {x}+1"))
        .contains(
            new MapsPlace(
                "170 Trần Duy Hưng, Yên Hòa, Hà Nội",
                21.0083,
                105.8411,
                "goong-place-1",
                "Hà Nội",
                null,
                "Yên Hòa"));
    server.verify();
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 geocode không có compound thì đọc address_components")
  void geocode_readsAddressComponents() {
    respondJson(
        GoongMapsClient.GEOCODE_PATH,
        """
        {"status": "OK", "results": [{
          "formatted_address": "A", "place_id": "p",
          "geometry": {"location": {"lat": 10, "lng": 106}},
          "address_components": [
            {"long_name": "Phường Sài Gòn", "types": ["administrative_area_level_3", "political"]},
            {"long_name": "Quận 1", "types": ["administrative_area_level_2"]},
            {"long_name": "Hồ Chí Minh", "types": ["administrative_area_level_1"]}]}]}
        """);

    assertThat(client.geocode("A"))
        .contains(new MapsPlace("A", 10, 106, "p", "Hồ Chí Minh", "Quận 1", "Phường Sài Gòn"));
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 thiếu phần địa chỉ có cấu trúc thì province, district, ward là null")
  void geocode_withoutStructuredAddress() {
    respondJson(
        GoongMapsClient.GEOCODE_PATH,
        """
        {"status": "OK", "results": [{"formatted_address": "A", "place_id": "p",
          "address_components": [{"long_name": "A", "short_name": "A"}],
          "geometry": {"location": {"lat": 10, "lng": 106}}}]}
        """);

    assertThat(client.geocode("A"))
        .contains(new MapsPlace("A", 10, 106, "p", null, null, null));
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 reverse gửi latlng và api_key, trả đúng model")
  void reverse_success() {
    server
        .expect(requestTo(Matchers.startsWith(BASE_URL + GoongMapsClient.REVERSE_PATH + "?")))
        .andExpect(queryParam("api_key", FAKE_KEY))
        .andExpect(queryParam("latlng", "21.0083%2C105.8411"))
        .andRespond(
            withSuccess(
                "{\"results\": [" + PLACE + "], \"status\": \"OK\"}", MediaType.APPLICATION_JSON));

    assertThat(client.reverse(21.0083, 105.8411))
        .hasValueSatisfying(
            place -> {
              assertThat(place.placeId()).isEqualTo("goong-place-1");
              assertThat(place.ward()).isEqualTo("Yên Hòa");
            });
    server.verify();
  }

  @Test
  @DisplayName("N-01 autocomplete gửi input, sessiontoken, location, api_key và đọc structured_formatting")
  void autocomplete_success() {
    server
        .expect(requestTo(Matchers.startsWith(BASE_URL + GoongMapsClient.AUTOCOMPLETE_PATH + "?")))
        .andExpect(queryParam("api_key", FAKE_KEY))
        .andExpect(queryParam("input", "Tran"))
        .andExpect(queryParam("sessiontoken", "session-1"))
        .andExpect(queryParam("location", "21.5%2C105.25"))
        .andRespond(
            withSuccess(
                """
                {"status": "OK", "predictions": [
                  {"place_id": "p1", "description": "170 Trần Duy Hưng, Hà Nội",
                   "structured_formatting": {"main_text": "170 Trần Duy Hưng", "secondary_text": "Hà Nội"}},
                  {"place_id": "p2", "description": "Chỉ có mô tả"},
                  {"description": "Không có place_id"}]}
                """,
                MediaType.APPLICATION_JSON));

    assertThat(client.autocomplete(new AutocompleteQuery("Tran", "session-1", 21.5, 105.25)))
        .containsExactly(
            new MapsSuggestion("p1", "170 Trần Duy Hưng, Hà Nội", "170 Trần Duy Hưng", "Hà Nội"),
            new MapsSuggestion("p2", "Chỉ có mô tả", "Chỉ có mô tả", null));
    server.verify();
  }

  @Test
  @DisplayName("N-01 autocomplete không gửi sessiontoken và location khi không có")
  void autocomplete_optionalParamsOmitted() {
    server
        .expect(request -> assertThat(request.getURI().getRawQuery())
            .doesNotContain("sessiontoken", "location"))
        .andRespond(
            withSuccess("{\"status\":\"OK\",\"predictions\":[]}", MediaType.APPLICATION_JSON));

    assertThat(client.autocomplete(SIMPLE_QUERY)).isEmpty();
    server.verify();
  }

  @Test
  @DisplayName("N-02 placeDetail gửi place_id, sessiontoken, api_key và đọc result")
  void placeDetail_success() {
    server
        .expect(requestTo(Matchers.startsWith(BASE_URL + GoongMapsClient.PLACE_DETAIL_PATH + "?")))
        .andExpect(queryParam("api_key", FAKE_KEY))
        .andExpect(queryParam("place_id", "goong-place-1"))
        .andExpect(queryParam("sessiontoken", "session-1"))
        .andRespond(
            withSuccess(
                "{\"result\": " + PLACE + ", \"status\": \"OK\"}", MediaType.APPLICATION_JSON));

    assertThat(client.placeDetail("goong-place-1", "session-1"))
        .hasValueSatisfying(
            place -> {
              assertThat(place.latitude()).isEqualTo(21.0083);
              assertThat(place.longitude()).isEqualTo(105.8411);
              assertThat(place.province()).isEqualTo("Hà Nội");
            });
    server.verify();
  }

  @Test
  @DisplayName("N-01 N-02 DEL-GEO-01 ZERO_RESULTS trả rỗng cho cả 4 chức năng")
  void zeroResults_returnsEmpty() {
    String body = "{\"status\": \"ZERO_RESULTS\"}";
    respondJson(GoongMapsClient.GEOCODE_PATH, body);
    respondJson(GoongMapsClient.REVERSE_PATH, body);
    respondJson(GoongMapsClient.AUTOCOMPLETE_PATH, body);
    respondJson(GoongMapsClient.PLACE_DETAIL_PATH, body);

    assertThat(client.geocode("A")).isEmpty();
    assertThat(client.reverse(10, 106)).isEmpty();
    assertThat(client.autocomplete(SIMPLE_QUERY)).isEmpty();
    assertThat(client.placeDetail("p", null)).isEmpty();
    server.verify();
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 danh sách results rỗng hoặc result rỗng trả rỗng")
  void emptyResults_returnsEmpty() {
    respondJson(GoongMapsClient.GEOCODE_PATH, "{\"status\": \"OK\", \"results\": []}");
    respondJson(GoongMapsClient.PLACE_DETAIL_PATH, "{\"status\": \"OK\", \"result\": {}}");

    assertThat(client.geocode("A")).isEmpty();
    assertThat(client.placeDetail("p", null)).isEmpty();
  }

  @ParameterizedTest(name = "HTTP {0}")
  @ValueSource(ints = {401, 403})
  @DisplayName("N-01 DEL-GEO-01 HTTP 401/403 được service ánh xạ thành 503")
  void accessDeniedHttpStatus_mapsTo503(int status) {
    server
        .expect(request -> {})
        .andRespond(
            withStatus(HttpStatus.valueOf(status))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\": {\"code\": \"FORBIDDEN\"}}"));

    assertMappedTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE);
  }

  @Test
  @DisplayName("N-01 DEL-GEO-01 REQUEST_DENIED được service ánh xạ thành 503")
  void requestDenied_mapsTo503() {
    respondJson(GoongMapsClient.AUTOCOMPLETE_PATH, "{\"status\": \"REQUEST_DENIED\"}");

    assertMappedTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "{\"status\": \"OVER_QUERY_LIMIT\", \"predictions\": []}",
        "{\"status\": \"OK\"}",
        "{\"predictions\": \"x\"}",
        "[]",
        "<html>oops</html>",
        ""
      })
  @DisplayName("N-01 DEL-GEO-01 OVER_QUERY_LIMIT và JSON lạ được service ánh xạ thành 502")
  void quotaOrUnreadableBody_mapsTo502(String body) {
    respondJson(GoongMapsClient.AUTOCOMPLETE_PATH, body);

    assertMappedTo(ErrorCode.GEOCODING_API_ERROR);
  }

  @ParameterizedTest(name = "HTTP {0}")
  @ValueSource(ints = {404, 429, 500, 503})
  @DisplayName("N-01 DEL-GEO-01 HTTP 5xx, 429 và 404 sai đường dẫn được service ánh xạ thành 502")
  void upstreamHttpError_mapsTo502(int status) {
    server.expect(request -> {}).andRespond(withStatus(HttpStatus.valueOf(status)));

    assertMappedTo(ErrorCode.GEOCODING_API_ERROR);
  }

  @Test
  @DisplayName("N-02 DEL-GEO-01 kết quả thiếu toạ độ là lỗi nhà cung cấp, không trả (0, 0)")
  void missingLocation_isUpstreamError() {
    respondJson(
        GoongMapsClient.GEOCODE_PATH,
        "{\"status\": \"OK\", \"results\": [{\"formatted_address\": \"A\"}]}");

    MapsClientException ex =
        catchThrowableOfType(MapsClientException.class, () -> client.geocode("A"));
    assertThat(ex.getReason()).isEqualTo(Reason.UPSTREAM_ERROR);
  }

  @Test
  @DisplayName("N-01 DEL-GEO-01 read-timeout trong cấu hình có hiệu lực, timeout thành 502")
  void readTimeout_isApplied() throws IOException {
    CountDownLatch release = new CountDownLatch(1);
    HttpServer slow =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    slow.createContext(
        "/",
        exchange -> {
          try {
            release.await();
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
          exchange.close();
        });
    slow.start();
    try {
      String url = "http://127.0.0.1:" + slow.getAddress().getPort();
      client = new GoongMapsClient(properties(url, Duration.ofMillis(200)));

      assertMappedTo(ErrorCode.GEOCODING_API_ERROR);
    } finally {
      release.countDown();
      slow.stop(0);
    }
  }

  @Test
  @DisplayName("N-01 DEL-GEO-01 API key không xuất hiện trong log, kể cả DEBUG, và trong thông điệp lỗi")
  void apiKey_neverLogged() {
    Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    Level previous = root.getLevel();
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    root.addAppender(appender);
    root.setLevel(Level.DEBUG);
    try {
      // Lỗi mạng gốc chứa nguyên URL kèm key, như HttpURLConnection vẫn làm.
      server
          .expect(request -> {})
          .andRespond(
              withException(
                  new SocketTimeoutException(
                      "timeout for URL: " + BASE_URL + "/x?input=a&api_key=" + FAKE_KEY)));
      server.expect(request -> {}).andRespond(withStatus(HttpStatus.FORBIDDEN));

      assertMappedTo(ErrorCode.GEOCODING_API_ERROR);
      assertMappedTo(ErrorCode.GEOCODING_SERVICE_UNAVAILABLE);
    } finally {
      root.setLevel(previous);
      root.detachAppender(appender);
    }

    assertThat(appender.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .anyMatch(message -> message.contains("api_key=***"))
        .noneMatch(message -> message.contains(FAKE_KEY));
    assertThat(appender.list)
        .filteredOn(event -> event.getThrowableProxy() != null)
        .noneMatch(event -> ThrowableProxyUtil.asString(event.getThrowableProxy()).contains(FAKE_KEY));
    assertThat(appender.list)
        .anyMatch(
            event ->
                event.getLevel() == Level.WARN && event.getFormattedMessage().contains("HTTP 403"));
  }

  @Test
  @DisplayName("N-01 DEL-GEO-01 hàm che key xử lý api_key, key và không đụng chữ khác")
  void apiKeyMasker() {
    assertThat(ApiKeyMasker.mask("GET https://h/p?api_key=abc&input=x"))
        .isEqualTo("GET https://h/p?api_key=***&input=x");
    assertThat(ApiKeyMasker.mask("https://h/p?address=x&key=abc\": timeout"))
        .isEqualTo("https://h/p?address=x&key=***\": timeout");
    assertThat(ApiKeyMasker.mask("không có gì")).isEqualTo("không có gì");
    assertThat(ApiKeyMasker.mask(null)).isNull();
    assertThat(properties(BASE_URL, Duration.ofSeconds(1)).toString()).doesNotContain(FAKE_KEY);
  }

  /** Gọi autocomplete qua service thật, kiểm mã lỗi và message trả cho FE không lộ key. */
  private void assertMappedTo(ErrorCode expected) {
    GeocodingServiceImpl service = new GeocodingServiceImpl(client);
    BusinessException ex =
        catchThrowableOfType(
            BusinessException.class, () -> service.autocomplete("170 Tran", null, null, null, 5));
    assertThat(ex).isNotNull();
    assertThat(ex.getErrorCode()).isEqualTo(expected);
    assertThat(ex.getMessage()).doesNotContain(FAKE_KEY, "api_key", "goong");
    assertThat(ex.getProperties()).isEmpty();
  }
}
