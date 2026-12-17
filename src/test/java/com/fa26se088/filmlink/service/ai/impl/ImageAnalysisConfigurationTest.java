package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.client.maps.GoongProperties;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * UC40, N-01: khối {@code ai.image-analysis} và khối {@code maps} trong {@code application.yml} nằm
 * đúng chỗ. Hai khối này từng conflict khi merge F-24; thụt lề sai thì app vẫn khởi động bằng giá
 * trị mặc định trong code nên lỗi không lộ ra.
 *
 * <p>Chỉ đọc file yml, không đọc {@code .env} hay biến môi trường của máy, nên kết quả như nhau ở
 * mọi máy.
 */
class ImageAnalysisConfigurationTest {

  private final MutablePropertySources sources = new MutablePropertySources();
  private PropertySourcesPropertyResolver resolver;

  @BeforeEach
  void loadApplicationYml() throws IOException {
    new YamlPropertySourceLoader()
        .load("application.yml", new ClassPathResource("application.yml"))
        .forEach(sources::addLast);
    resolver = new PropertySourcesPropertyResolver(sources);
  }

  @Test
  @DisplayName("UC40: application.yml có image-analysis.timeout = 8s, max-attempts = 3, daily-image-quota = 200")
  void imageAnalysis_isUnderAi() {
    // Đọc thẳng property: record có giá trị mặc định 8s / 3 nên chỉ bind thì không phát hiện được.
    assertThat(resolver.getProperty("filmlink.ai.image-analysis.timeout")).isEqualTo("8s");
    assertThat(resolver.getProperty("filmlink.ai.image-analysis.max-attempts")).isEqualTo("3");
    assertThat(resolver.getProperty("filmlink.ai.image-analysis.daily-image-quota"))
        .isEqualTo("200");
    assertThat(resolver.getProperty("filmlink.jobs.image-analysis-retry.cron")).isNotBlank();

    ImageAnalysisProperties properties = bindImageAnalysis();
    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(8));
    assertThat(properties.maxAttempts()).isEqualTo(3);
    assertThat(properties.dailyImageQuota()).isEqualTo(200);
  }

  @Test
  @DisplayName("N-01: application.yml có filmlink.maps.provider = goong và khối filmlink.maps.goong")
  void maps_isUnderFilmlink() {
    assertThat(resolver.getProperty("filmlink.maps.provider")).isEqualTo("goong");
    assertThat(resolver.getProperty("filmlink.maps.goong.base-url"))
        .isEqualTo("https://rsapi.goong.io");
    assertThat(
            Binder.get(environment())
                .bind("filmlink.maps.goong", GoongProperties.class)
                .get()
                .readTimeout())
        .isEqualTo(Duration.ofSeconds(5));
    assertThat(resolver.containsProperty("filmlink.ai.maps.provider")).isFalse();
  }

  @Test
  @DisplayName("UC40: mặc định TẮT; chỉ bật khi IMAGE_ANALYSIS_ENABLED=true")
  void enabled_onlyByEnvironmentVariable() {
    assertThat(bindImageAnalysis().enabled()).isFalse();
    assertThat(new ImageAnalysisProperties(null, null, null, null).enabled()).isFalse();

    sources.addFirst(new MapPropertySource("env", Map.of("IMAGE_ANALYSIS_ENABLED", "true")));
    assertThat(bindImageAnalysis().enabled()).isTrue();
  }

  private ImageAnalysisProperties bindImageAnalysis() {
    return Binder.get(environment())
        .bind("filmlink.ai.image-analysis", ImageAnalysisProperties.class)
        .get();
  }

  /** Environment chỉ có {@link #sources}, không có system properties / biến môi trường. */
  private ConfigurableEnvironment environment() {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().stream()
        .map(PropertySource::getName)
        .toList()
        .forEach(environment.getPropertySources()::remove);
    sources.forEach(environment.getPropertySources()::addLast);
    return environment;
  }
}
