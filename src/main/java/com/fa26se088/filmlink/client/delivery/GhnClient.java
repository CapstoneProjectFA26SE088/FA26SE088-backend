package com.fa26se088.filmlink.client.delivery;

import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Cấu hình {@link RestClient} gọi API GHN với timeout kết nối 3s và đọc 10s. */
@Configuration
@ConditionalOnProperty(prefix = "delivery.ghn", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(GhnProperties.class)
public class GhnClient {

  @Bean
  RestClient ghnRestClient(GhnProperties p) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(3_000);
    factory.setReadTimeout(10_000);
    return RestClient.builder()
        .requestFactory(factory)
        .baseUrl(Objects.requireNonNullElse(p.baseUrl(), ""))
        .defaultHeader("Token", Objects.requireNonNullElse(p.token(), ""))
        .defaultHeader("ShopId", Objects.requireNonNullElse(p.shopId(), ""))
        .build();
  }
}
