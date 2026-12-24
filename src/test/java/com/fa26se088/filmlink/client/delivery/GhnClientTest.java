package com.fa26se088.filmlink.client.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

class GhnClientTest {

  @Test
  @DisplayName("B3-01 GhnProperties binds nested delivery.ghn.webhook.secret")
  void ghnProperties_bindsNestedWebhookSecret() {
    MapConfigurationPropertySource source =
        new MapConfigurationPropertySource(
            Map.of(
                "delivery.ghn.enabled", "true",
                "delivery.ghn.base-url", "https://dev-online-gateway.ghn.vn",
                "delivery.ghn.token", "ghn-api-token",
                "delivery.ghn.shop-id", "123456",
                "delivery.ghn.webhook.secret", "wh-secret-xyz"));

    GhnProperties props = new Binder(source).bind("delivery.ghn", GhnProperties.class).get();

    assertThat(props.enabled()).isTrue();
    assertThat(props.baseUrl()).isEqualTo("https://dev-online-gateway.ghn.vn");
    assertThat(props.token()).isEqualTo("ghn-api-token");
    assertThat(props.shopId()).isEqualTo("123456");
    assertThat(props.webhookSecret()).isEqualTo("wh-secret-xyz");
  }

  @Test
  @DisplayName("B3-02 GhnClient wires SimpleClientHttpRequestFactory and omits WebhookToken header")
  void ghnRestClient_wiresRequestFactoryAndOmitsWebhookTokenHeader() {
    GhnProperties props =
        new GhnProperties(
            true,
            "https://dev-online-gateway.ghn.vn",
            "ghn-api-token",
            "123456",
            "wh-secret-must-not-leak");

    RestClient client = new GhnClient().ghnRestClient(props);

    Object requestFactory = ReflectionTestUtils.getField(client, "clientRequestFactory");
    assertThat(requestFactory).isInstanceOf(SimpleClientHttpRequestFactory.class);
    assertThat(ReflectionTestUtils.getField(requestFactory, "connectTimeout")).isEqualTo(3_000);
    assertThat(ReflectionTestUtils.getField(requestFactory, "readTimeout")).isEqualTo(10_000);

    HttpHeaders defaultHeaders = (HttpHeaders) ReflectionTestUtils.getField(client, "defaultHeaders");
    assertThat(defaultHeaders).isNotNull();
    assertThat(defaultHeaders.getFirst("Token")).isEqualTo("ghn-api-token");
    assertThat(defaultHeaders.getFirst("ShopId")).isEqualTo("123456");
    assertThat(defaultHeaders.containsHeader("WebhookToken")).isFalse();
  }
}
