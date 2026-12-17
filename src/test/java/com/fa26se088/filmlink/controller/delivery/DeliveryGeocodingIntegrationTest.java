package com.fa26se088.filmlink.controller.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.maps.GoongMapsClient;
import com.fa26se088.filmlink.client.maps.MapsClient;
import com.google.maps.GeoApiContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * N-01, N-02 (DEL-GEO-01): endpoint geocoding qua security thật. Key để trống bằng cấu hình của test
 * nên không bao giờ gọi Goong thật, kể cả khi máy dev có {@code GOONG_API_KEY}.
 */
@SpringBootTest(properties = {"filmlink.maps.provider=goong", "filmlink.maps.goong.api-key="})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeliveryGeocodingIntegrationTest {

  private static final String BASE = "/api/v1/delivery/geocoding";

  @Autowired private MockMvc mockMvc;
  @Autowired private ApplicationContext context;

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"/autocomplete?input=170 Tran", "/places/goong-place-1"})
  @DisplayName("N-01 N-02 chưa đăng nhập gọi endpoint mới trả 401")
  void anonymous_returns401(String path) throws Exception {
    mockMvc.perform(get(BASE + path)).andExpect(status().isUnauthorized());
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "/forward?address=Hanoi",
        "/reverse?lat=21&lng=105",
        "/autocomplete?input=170 Tran",
        "/places/goong-place-1"
      })
  @DisplayName("N-01 N-02 DEL-GEO-01 đã đăng nhập nhưng thiếu GOONG_API_KEY trả 503")
  void missingKey_returns503(String path) throws Exception {
    mockMvc
        .perform(get(BASE + path).with(user("photographer")))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.errorCode").value("GEOCODING_SERVICE_UNAVAILABLE"));
  }

  @Test
  @DisplayName("DEL-GEO-01 chạy goong thì không tạo bean Google")
  void goongProvider_hasNoGoogleBean() {
    assertThat(context.getBean(MapsClient.class)).isInstanceOf(GoongMapsClient.class);
    assertThat(context.getBeansOfType(GeoApiContext.class)).isEmpty();
  }
}
