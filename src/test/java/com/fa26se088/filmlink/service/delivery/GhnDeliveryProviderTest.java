package com.fa26se088.filmlink.service.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fa26se088.filmlink.client.delivery.GhnProperties;
import com.fa26se088.filmlink.dto.delivery.ContactAddress;
import com.fa26se088.filmlink.dto.delivery.TrackingEvent;
import com.fa26se088.filmlink.dto.delivery.request.ShipmentRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResult;
import com.fa26se088.filmlink.entity.delivery.enums.DeliveryStatus;
import com.fa26se088.filmlink.exception.DeliveryProviderException;
import com.fa26se088.filmlink.exception.InvalidWebhookException;
import com.fa26se088.filmlink.mapper.delivery.GhnStatusMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class GhnDeliveryProviderTest {

  private static final String BASE_URL = "https://dev-online-gateway.ghn.vn";
  private static final String WEBHOOK_SECRET = "ghn-test-webhook-secret";

  private MockRestServiceServer server;
  private GhnDeliveryProvider provider;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
    server = MockRestServiceServer.bindTo(builder).build();
    RestClient restClient = builder.build();
    GhnProperties props =
        new GhnProperties(true, BASE_URL, "test-token", "12345", WEBHOOK_SECRET);
    provider = new GhnDeliveryProvider(restClient, props, new GhnStatusMapper(), new ObjectMapper());
  }

  private static ShipmentRequest sampleRequest(long codAmount, String districtCode) {
    ContactAddress sender =
        new ContactAddress("Lab A", "0901234567", "123 Le Loi", "20101", "1442", "202");
    ContactAddress receiver =
        new ContactAddress("Nguyen Van B", "0912345678", "456 Nguyen Hue", "20102", districtCode, "202");
    return new ShipmentRequest("FL-ORD-001", sender, receiver, 500, codAmount, 300_000L, "Fragile film");
  }

  // -------------------------------------------------------------------------
  // Func08: GhnDeliveryProvider.create
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func08-UTCID01 create standard shipment returns CREATED with fee and orderCode")
  void create_standardShipment_returnsCreatedResult() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andRespond(
            withSuccess(
                "{\"code\":200,\"message\":\"Success\",\"data\":{\"order_code\":\"GHN12345\",\"total_fee\":32000}}",
                MediaType.APPLICATION_JSON));

    ShipmentResult res = provider.create(sampleRequest(0L, "1442"), "idem-1");

    assertThat(res.providerOrderId()).isEqualTo("GHN12345");
    assertThat(res.trackingCode()).isEqualTo("GHN12345");
    assertThat(res.fee()).isEqualTo(32_000L);
    assertThat(res.status()).isEqualTo(DeliveryStatus.CREATED);
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID02 create COD shipment sends cod_amount and returns CREATED")
  void create_codShipment_returnsCreatedResult() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withSuccess(
                "{\"code\":200,\"message\":\"Success\",\"data\":{\"order_code\":\"GHN_COD_9\",\"total_fee\":45000}}",
                MediaType.APPLICATION_JSON));

    ShipmentResult res = provider.create(sampleRequest(250_000L, "1442"), "idem-2");

    assertThat(res.providerOrderId()).isEqualTo("GHN_COD_9");
    assertThat(res.fee()).isEqualTo(45_000L);
    assertThat(res.status()).isEqualTo(DeliveryStatus.CREATED);
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID03 create boundary null total_fee defaults feeVnd to 0")
  void create_nullTotalFee_defaultsToZero() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withSuccess(
                "{\"code\":200,\"message\":\"Success\",\"data\":{\"order_code\":\"GHN_ZERO\",\"total_fee\":null}}",
                MediaType.APPLICATION_JSON));

    ShipmentResult res = provider.create(sampleRequest(0L, "1442"), "idem-3");

    assertThat(res.providerOrderId()).isEqualTo("GHN_ZERO");
    assertThat(res.fee()).isZero();
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID04 create boundary zero weight/declaredValue still returns CREATED")
  void create_zeroWeightAndDeclaredValue_returnsCreated() {
    ContactAddress addr = new ContactAddress("A", "0900000000", "Street 1", "20101", "1442", "202");
    ShipmentRequest req = new ShipmentRequest("FL-ORD-002", addr, addr, 0, 0L, 0L, "");
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withSuccess(
                "{\"code\":200,\"message\":\"Success\",\"data\":{\"order_code\":\"GHN_MIN\",\"total_fee\":0}}",
                MediaType.APPLICATION_JSON));

    ShipmentResult res = provider.create(req, "idem-4");

    assertThat(res.fee()).isZero();
    assertThat(res.status()).isEqualTo(DeliveryStatus.CREATED);
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID05 create GHN HTTP 500 throws DeliveryProviderException")
  void create_httpServerError_throwsDeliveryProviderException() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withServerError());

    assertThatThrownBy(() -> provider.create(sampleRequest(0L, "1442"), "idem-5"))
        .isInstanceOf(DeliveryProviderException.class)
        .hasMessageContaining("GHN trả HTTP");
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID06 create GHN envelope code != 200 throws DeliveryProviderException")
  void create_envelopeErrorCode_throwsDeliveryProviderException() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            withSuccess(
                "{\"code\":400,\"message\":\"Invalid ward code\",\"data\":null}",
                MediaType.APPLICATION_JSON));

    assertThatThrownBy(() -> provider.create(sampleRequest(0L, "1442"), "idem-6"))
        .isInstanceOf(DeliveryProviderException.class)
        .hasMessageContaining("Invalid ward code");
    server.verify();
  }

  @Test
  @DisplayName("Func08-UTCID07 create network IO timeout throws DeliveryProviderException")
  void create_networkTimeout_throwsDeliveryProviderException() {
    server
        .expect(requestTo(BASE_URL + "/shiip/public-api/v2/shipping-order/create"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(
            request -> {
              throw new IOException("Read timed out");
            });

    assertThatThrownBy(() -> provider.create(sampleRequest(0L, "1442"), "idem-7"))
        .isInstanceOf(DeliveryProviderException.class)
        .hasMessageContaining("Không kết nối được GHN");
    server.verify();
  }

  // -------------------------------------------------------------------------
  // Func09: GhnDeliveryProvider.parseWebhook
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func09-UTCID01 parseWebhook valid token and delivered payload returns normalized TrackingEvent")
  void parseWebhook_validDeliveredPayload_returnsTrackingEvent() {
    String rawBody =
        "{\"OrderCode\":\"GHN999\",\"ClientOrderCode\":\"FL-ORD-001\",\"Status\":\"delivered\","
            + "\"Time\":\"2026-12-19T10:15:30+07:00\"}";

    TrackingEvent event = provider.parseWebhook(rawBody, Map.of("Token", WEBHOOK_SECRET));

    assertThat(event.providerCode()).isEqualTo("ghn");
    assertThat(event.providerOrderId()).isEqualTo("GHN999");
    assertThat(event.clientOrderCode()).isEqualTo("FL-ORD-001");
    assertThat(event.status()).isEqualTo(DeliveryStatus.DELIVERED);
    assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-19T03:15:30Z"));
    assertThat(event.eventId()).hasSize(64);
  }

  @Test
  @DisplayName("Func09-UTCID02 parseWebhook same payload produces deterministic idempotency eventId")
  void parseWebhook_samePayload_deterministicEventId() {
    String rawBody =
        "{\"OrderCode\":\"GHN999\",\"ClientOrderCode\":\"FL-ORD-001\",\"Status\":\"picked\","
            + "\"Time\":\"2026-12-19T10:15:30+07:00\"}";

    TrackingEvent first = provider.parseWebhook(rawBody, Map.of("Token", WEBHOOK_SECRET));
    TrackingEvent second = provider.parseWebhook(rawBody, Map.of("Token", WEBHOOK_SECRET));

    assertThat(first.eventId()).isEqualTo(second.eventId());
    assertThat(first.status()).isEqualTo(DeliveryStatus.PICKED_UP);
  }

  @Test
  @DisplayName("Func09-UTCID03 parseWebhook boundary blank Time falls back to current Instant")
  void parseWebhook_blankTime_fallsBackToNow() {
    String rawBody = "{\"OrderCode\":\"GHN999\",\"Status\":\"delivering\",\"Time\":\"\"}";

    TrackingEvent event = provider.parseWebhook(rawBody, Map.of("Token", WEBHOOK_SECRET));

    assertThat(event.status()).isEqualTo(DeliveryStatus.DELIVERING);
    assertThat(event.occurredAt()).isNotNull();
  }

  @Test
  @DisplayName("Func09-UTCID04 parseWebhook boundary unparseable Time and unknown status handled safely")
  void parseWebhook_invalidTimeAndUnknownStatus_returnsNullStatusAndFallbackTime() {
    String rawBody =
        "{\"OrderCode\":\"GHN999\",\"Status\":\"unknown_future_state\",\"Time\":\"not-a-date\"}";

    TrackingEvent event = provider.parseWebhook(rawBody, Map.of("Token", WEBHOOK_SECRET));

    assertThat(event.status()).isNull();
    assertThat(event.occurredAt()).isNotNull();
  }

  @Test
  @DisplayName("Func09-UTCID05 parseWebhook invalid Token throws InvalidWebhookException")
  void parseWebhook_wrongToken_throwsInvalidWebhookException() {
    String rawBody = "{\"OrderCode\":\"GHN999\",\"Status\":\"delivered\"}";

    assertThatThrownBy(() -> provider.parseWebhook(rawBody, Map.of("Token", "wrong-secret")))
        .isInstanceOf(InvalidWebhookException.class)
        .hasMessageContaining("Sai token webhook GHN");
  }

  @Test
  @DisplayName("Func09-UTCID06 parseWebhook missing Token header throws InvalidWebhookException")
  void parseWebhook_missingTokenHeader_throwsInvalidWebhookException() {
    String rawBody = "{\"OrderCode\":\"GHN999\",\"Status\":\"delivered\"}";

    assertThatThrownBy(() -> provider.parseWebhook(rawBody, Map.of()))
        .isInstanceOf(InvalidWebhookException.class)
        .hasMessageContaining("Sai token webhook GHN");
  }

  @Test
  @DisplayName("Func09-UTCID07 parseWebhook malformed JSON throws InvalidWebhookException")
  void parseWebhook_malformedJson_throwsInvalidWebhookException() {
    assertThatThrownBy(() -> provider.parseWebhook("{invalid-json", Map.of("Token", WEBHOOK_SECRET)))
        .isInstanceOf(InvalidWebhookException.class)
        .hasMessageContaining("Payload GHN không hợp lệ");
  }

  @Test
  @DisplayName("B3-03 parseWebhook accepts case-insensitive token header")
  void parseWebhook_lowercaseTokenHeader_succeeds() {
    String rawBody =
        "{\"OrderCode\":\"GHN999\",\"ClientOrderCode\":\"FL-ORD-001\",\"Status\":\"delivered\","
            + "\"Time\":\"2026-12-19T10:15:30+07:00\"}";

    TrackingEvent event = provider.parseWebhook(rawBody, Map.of("token", WEBHOOK_SECRET));

    assertThat(event.providerOrderId()).isEqualTo("GHN999");
    assertThat(event.status()).isEqualTo(DeliveryStatus.DELIVERED);
  }

  @Test
  @DisplayName("B3-04 parseWebhook fails closed when webhook secret is blank or null")
  void parseWebhook_blankOrNullSecret_failsClosed() {
    RestClient restClient = RestClient.builder().baseUrl(BASE_URL).build();
    GhnDeliveryProvider blankSecretProvider =
        new GhnDeliveryProvider(
            restClient,
            new GhnProperties(true, BASE_URL, "t", "1", "   "),
            new GhnStatusMapper(),
            new ObjectMapper());
    GhnDeliveryProvider nullSecretProvider =
        new GhnDeliveryProvider(
            restClient,
            new GhnProperties(true, BASE_URL, "t", "1", (GhnProperties.Webhook) null),
            new GhnStatusMapper(),
            new ObjectMapper());
    String rawBody = "{\"OrderCode\":\"GHN999\",\"Status\":\"delivered\"}";

    assertThatThrownBy(() -> blankSecretProvider.parseWebhook(rawBody, Map.of("Token", "   ")))
        .isInstanceOf(InvalidWebhookException.class);
    assertThatThrownBy(() -> nullSecretProvider.parseWebhook(rawBody, Map.of("Token", "")))
        .isInstanceOf(InvalidWebhookException.class);
  }

  @Test
  @DisplayName("B3-05 create and quote reject non-numeric districtCode with DeliveryProviderException")
  void createAndQuote_nonNumericDistrictCode_throwsDeliveryProviderException() {
    ShipmentRequest badRequest = sampleRequest(0L, "Quận 1");

    assertThatThrownBy(() -> provider.create(badRequest, "idem-bad"))
        .isInstanceOf(DeliveryProviderException.class)
        .hasMessageContaining("Mã quận/huyện GHN không hợp lệ");
    assertThatThrownBy(() -> provider.quote(badRequest))
        .isInstanceOf(DeliveryProviderException.class)
        .hasMessageContaining("Mã quận/huyện GHN không hợp lệ");
  }
}
