package com.fa26se088.filmlink.client.llm;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình OpenAI, prefix {@code filmlink.ai.openai}. {@code apiKey} là bí mật, chỉ đọc từ biến môi
 * trường {@code OPENAI_API_KEY}, mặc định trống: khi đó {@link OpenAiLlmClient#isAvailable()} trả
 * {@code false} và chatbot trả câu trả lời dự phòng (build / test không bao giờ cần key).
 *
 * <p>Model embedding không nằm ở đây: đọc từ tham số hệ thống {@code EMBEDDING_MODEL}.
 *
 * @param apiKey API key ({@code OPENAI_API_KEY}), có thể trống
 * @param chatModel model chat ({@code OPENAI_CHAT_MODEL}, mặc định {@code gpt-6-luna})
 * @param reasoningEffort mức reasoning ({@code OPENAI_REASONING_EFFORT}): {@code none}, {@code low},
 *     {@code medium}, {@code high}, {@code xhigh} hoặc {@code max}; trống = {@code none}, giá trị khác
 *     thì app không khởi động. Chỉ gửi cho model có reasoning. Khác {@code none} thì token reasoning
 *     tính vào giới hạn token output của từng lần gọi
 * @param baseUrl gốc API, không có {@code /} ở cuối ({@code OPENAI_BASE_URL})
 * @param timeout thời gian chờ tối đa cho kết nối và cho mỗi request
 */
@ConfigurationProperties(prefix = "filmlink.ai.openai")
public record OpenAiProperties(
    String apiKey, String chatModel, String reasoningEffort, String baseUrl, Duration timeout) {

  /** Tắt reasoning: nhanh, rẻ, và là mức duy nhất cho phép gửi {@code temperature}. */
  public static final String REASONING_EFFORT_NONE = "none";

  private static final List<String> REASONING_EFFORTS =
      List.of(REASONING_EFFORT_NONE, "low", "medium", "high", "xhigh", "max");

  private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

  public OpenAiProperties {
    reasoningEffort = hasText(reasoningEffort) ? reasoningEffort.strip() : REASONING_EFFORT_NONE;
    if (!REASONING_EFFORTS.contains(reasoningEffort)) {
      throw new IllegalArgumentException(
          "filmlink.ai.openai.reasoning-effort (OPENAI_REASONING_EFFORT) must be one of "
              + REASONING_EFFORTS
              + ", got: "
              + reasoningEffort);
    }
    if (timeout == null || timeout.isZero() || timeout.isNegative()) {
      timeout = DEFAULT_TIMEOUT;
    }
  }

  /** Có key và URL để gọi API. */
  public boolean isConfigured() {
    return hasText(apiKey) && hasText(baseUrl) && hasText(chatModel);
  }

  /** {@code toString} mặc định của record in cả key: che đi. */
  @Override
  public String toString() {
    return "OpenAiProperties[apiKey="
        + (hasText(apiKey) ? "***" : "")
        + ", chatModel="
        + chatModel
        + ", reasoningEffort="
        + reasoningEffort
        + ", baseUrl="
        + baseUrl
        + ", timeout="
        + timeout
        + "]";
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
