package com.fa26se088.filmlink.client.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatRole;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Gọi OpenAI <b>thật</b> (tốn tiền, rất ít) để kiểm model nhận đúng các tham số {@link OpenAiLlmClient}
 * gửi. Bỏ qua khi không có {@code -Dllm.smoke=true}. Key chỉ đọc từ biến môi trường {@code
 * OPENAI_API_KEY}, không bao giờ in ra.
 *
 * <pre>
 * .\\mvnw.cmd test "-Dtest=OpenAiSmokeTest" "-Dllm.smoke=true"
 * </pre>
 *
 * <p>{@code -Dllm.model} đổi model (mặc định {@code gpt-6-luna}). Nhiệt độ giống production: 0.2 cho
 * văn bản, 0.0 cho ảnh (UC57).
 */
@EnabledIfSystemProperty(named = "llm.smoke", matches = "true")
class OpenAiSmokeTest {

  private static final int MAX_TOKENS = 50;
  private static final int IMAGE_SIZE = 64;
  private static final int SQUARE_SIZE = 8;

  private OpenAiLlmClient client;

  @BeforeEach
  void createClient() {
    String apiKey = System.getenv("OPENAI_API_KEY");
    // Không đưa giá trị key vào assertion: thông báo lỗi sẽ in ra.
    assertThat(apiKey != null && !apiKey.isBlank())
        .as("Cần biến môi trường OPENAI_API_KEY khi llm.smoke=true")
        .isTrue();
    client =
        new OpenAiLlmClient(
            new OpenAiProperties(
                apiKey,
                System.getProperty("llm.model", "gpt-6-luna"),
                "none",
                "https://api.openai.com/v1",
                Duration.ofSeconds(30)));
  }

  @Test
  @DisplayName("Smoke: chat văn bản ở chế độ json_object")
  void chat() {
    call(
        "chat",
        () ->
            client.chat(
                List.of(
                    new ChatMessage(ChatRole.SYSTEM, "Respond with only one JSON object."),
                    new ChatMessage(ChatRole.USER, "Return exactly {\"ok\":true}")),
                new ChatOptions(true, 0.2, MAX_TOKENS)));
  }

  @Test
  @DisplayName("Smoke: chatWithImage với ảnh ô caro, detail high")
  void chatWithImage() throws IOException {
    byte[] jpeg = checkerboard();

    call(
        "chatWithImage",
        () ->
            client.chatWithImage(
                List.of(
                    new ChatMessage(
                        ChatRole.USER,
                        "What pattern is this? Answer as JSON: {\"pattern\":\"<one word>\"}")),
                jpeg,
                new ChatOptions(true, 0.0, MAX_TOKENS, null, "high")));
  }

  private static void call(String name, Supplier<ChatResult> request) {
    long start = System.nanoTime();
    ChatResult result = request.get();
    long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();

    System.out.printf(
        "[llm.smoke] %s: model=%s, promptTokens=%s, completionTokens=%s, %d ms, content=%s%n",
        name,
        result.model(),
        result.promptTokens(),
        result.completionTokens(),
        millis,
        result.content());
    assertThat(result.content()).startsWith("{").endsWith("}");
  }

  private static byte[] checkerboard() throws IOException {
    BufferedImage image = new BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < IMAGE_SIZE; y++) {
      for (int x = 0; x < IMAGE_SIZE; x++) {
        boolean white = (x / SQUARE_SIZE + y / SQUARE_SIZE) % 2 == 0;
        image.setRGB(x, y, white ? 0xFFFFFF : 0x000000);
      }
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    assertThat(ImageIO.write(image, "jpg", out)).isTrue();
    return out.toByteArray();
  }
}
