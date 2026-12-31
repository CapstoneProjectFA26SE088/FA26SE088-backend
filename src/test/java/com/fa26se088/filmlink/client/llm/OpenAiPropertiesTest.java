package com.fa26se088.filmlink.client.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Kiểm cấu hình {@code filmlink.ai.openai} lúc khởi động context. */
class OpenAiPropertiesTest {

  private static final String EFFORT = "filmlink.ai.openai.reasoning-effort=";

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(Config.class)
          .withPropertyValues("filmlink.ai.openai.chat-model=gpt-6-luna");

  @ParameterizedTest
  @ValueSource(strings = {"none", "low", "medium", "high", "xhigh", "max"})
  void validReasoningEffort_isBound(String effort) {
    runner
        .withPropertyValues(EFFORT + effort)
        .run(
            context ->
                assertThat(context.getBean(OpenAiProperties.class).reasoningEffort())
                    .isEqualTo(effort));
  }

  @Test
  @DisplayName("Không cấu hình hoặc để trống reasoning-effort → none")
  void missingReasoningEffort_isNone() {
    runner.run(
        context ->
            assertThat(context.getBean(OpenAiProperties.class).reasoningEffort()).isEqualTo("none"));
    runner
        .withPropertyValues(EFFORT)
        .run(
            context ->
                assertThat(context.getBean(OpenAiProperties.class).reasoningEffort())
                    .isEqualTo("none"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"minimal", "NONE", "off"})
  @DisplayName("reasoning-effort sai → context không khởi động, lỗi nêu tên cấu hình và giá trị hợp lệ")
  void invalidReasoningEffort_failsStartup(String effort) {
    runner
        .withPropertyValues(EFFORT + effort)
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(context.getStartupFailure())
                  .rootCause()
                  .isInstanceOf(IllegalArgumentException.class)
                  .hasMessageContaining("OPENAI_REASONING_EFFORT")
                  .hasMessageContaining("[none, low, medium, high, xhigh, max]")
                  .hasMessageContaining("got: " + effort);
            });
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(OpenAiProperties.class)
  static class Config {}
}
