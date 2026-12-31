package com.fa26se088.filmlink.client.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatRole;
import com.fa26se088.filmlink.client.llm.LlmClient.EmbeddingResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Client OpenAI gọi {@link HttpServer} trên 127.0.0.1 (base-url trỏ vào server test), không gọi
 * Internet, key là chuỗi giả.
 */
class OpenAiLlmClientTest {

  private static final String FAKE_KEY = "sk-test-not-a-real-key";

  private HttpServer server;
  private String baseUrl;

  private volatile int responseStatus = 200;
  private volatile String responseBody = "{}";
  private volatile long delayMillis;

  private volatile String lastMethod;
  private volatile String lastPath;
  private volatile String lastAuthorization;
  private volatile String lastBody;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(Executors.newFixedThreadPool(2));
    server.createContext("/", this::handle);
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  @Test
  void embed_postsToEmbeddingsWithBearerKey_andReadsVectorsInIndexOrder() {
    responseBody =
        """
        {"object":"list","model":"text-embedding-3-small",
         "data":[{"object":"embedding","index":1,"embedding":[0.5,-0.25]},
                 {"object":"embedding","index":0,"embedding":[1.0,0.0]}],
         "usage":{"prompt_tokens":7,"total_tokens":7}}
        """;

    EmbeddingResult result = client(FAKE_KEY).embed(List.of("một", "hai"), "text-embedding-3-small");

    assertThat(lastMethod).isEqualTo("POST");
    assertThat(lastPath).isEqualTo("/v1/embeddings");
    assertThat(lastAuthorization).isEqualTo("Bearer " + FAKE_KEY);
    assertThat(lastBody).contains("\"model\":\"text-embedding-3-small\"").contains("\"input\":[\"một\",\"hai\"]");
    assertThat(result.vectors()).hasSize(2);
    assertThat(result.vectors().get(0)).containsExactly(1.0f, 0.0f);
    assertThat(result.vectors().get(1)).containsExactly(0.5f, -0.25f);
    assertThat(result.model()).isEqualTo("text-embedding-3-small");
    assertThat(result.promptTokens()).isEqualTo(7);
  }

  @Test
  void chat_postsToChatCompletions_andReadsContentAndUsage() {
    responseBody =
        """
        {"id":"chatcmpl-1","model":"gpt-4o-mini-2024-07-18",
         "choices":[{"index":0,"message":{"role":"assistant","content":"  Tăng thời gian tráng.  "},
                     "finish_reason":"stop"}],
         "usage":{"prompt_tokens":120,"completion_tokens":15,"total_tokens":135}}
        """;

    ChatResult result =
        client(FAKE_KEY)
            .chat(
                List.of(
                    new ChatMessage(ChatRole.SYSTEM, "Chỉ dùng ngữ cảnh."),
                    new ChatMessage(ChatRole.USER, "Push một stop?")));

    assertThat(lastPath).isEqualTo("/v1/chat/completions");
    assertThat(lastAuthorization).isEqualTo("Bearer " + FAKE_KEY);
    assertThat(lastBody)
        .contains("\"model\":\"gpt-4o-mini\"")
        .contains("\"role\":\"system\"")
        .contains("\"role\":\"user\"")
        .contains("\"temperature\":0.2");
    assertThat(result.content()).isEqualTo("Tăng thời gian tráng.");
    assertThat(result.model()).isEqualTo("gpt-4o-mini-2024-07-18");
    assertThat(result.promptTokens()).isEqualTo(120);
    assertThat(result.completionTokens()).isEqualTo(15);
  }

  @Test
  @DisplayName("B1-09 chat với json_object gửi response_format, temperature và max_completion_tokens riêng")
  void chatWithJsonObjectOption_sendsResponseFormatAndTemperature() {
    responseBody =
        """
        {"model":"gpt-4o-mini",
         "choices":[{"index":0,"message":{"role":"assistant","content":"{\\"relevant\\":false}"}}],
         "usage":{"prompt_tokens":50,"completion_tokens":5}}
        """;

    ChatResult result =
        client(FAKE_KEY)
            .chat(
                List.of(new ChatMessage(ChatRole.USER, "ấm, in giấy mờ")),
                new ChatOptions(true, 0.4, 350));

    assertThat(lastBody)
        .contains("\"response_format\":{\"type\":\"json_object\"}")
        .contains("\"temperature\":0.4")
        .contains("\"max_completion_tokens\":350")
        .doesNotContain("\"max_tokens\"");
    assertThat(result.content()).isEqualTo("{\"relevant\":false}");
  }

  @Test
  @DisplayName(
      "B1-09 chat không tuỳ chọn giữ nguyên hành vi cũ, không gửi response_format / max_completion_tokens")
  void chatWithoutOptions_doesNotSendResponseFormat() {
    responseBody =
        """
        {"model":"gpt-4o-mini","choices":[{"message":{"content":"ok"}}]}
        """;

    client(FAKE_KEY).chat(List.of(new ChatMessage(ChatRole.USER, "hi")));

    assertThat(lastBody)
        .doesNotContain("response_format")
        .doesNotContain("max_completion_tokens")
        .doesNotContain("max_tokens")
        .contains("\"temperature\":0.2");
  }

  @Test
  @DisplayName(
      "B1-10 chatWithImage gắn ảnh vào message USER cuối: text + image_url data:image/jpeg,"
          + " detail low")
  void chatWithImage_sendsImageUrlPartWithLowDetail() {
    responseBody =
        """
        {"model":"gpt-4o-mini",
         "choices":[{"message":{"content":"{\\"temperature\\":5,\\"tint\\":0}"}}],
         "usage":{"prompt_tokens":140,"completion_tokens":20}}
        """;
    byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02};

    ChatResult result =
        client(FAKE_KEY)
            .chatWithImage(
                List.of(
                    new ChatMessage(ChatRole.SYSTEM, "system rules"),
                    new ChatMessage(ChatRole.USER, "balance this"),
                    new ChatMessage(ChatRole.ASSISTANT, "ok")),
                jpeg,
                new ChatOptions(true, 0.2, 150));

    String base64 = java.util.Base64.getEncoder().encodeToString(jpeg);
    assertThat(lastPath).isEqualTo("/v1/chat/completions");
    JsonNode body = JsonMapper.builder().build().readTree(lastBody);
    JsonNode messages = body.path("messages");
    assertThat(messages.size()).isEqualTo(3);
    assertThat(messages.get(0).path("role").stringValue()).isEqualTo("system");
    assertThat(messages.get(0).path("content").stringValue()).isEqualTo("system rules");
    assertThat(messages.get(2).path("content").stringValue()).isEqualTo("ok");
    JsonNode parts = messages.get(1).path("content");
    assertThat(messages.get(1).path("role").stringValue()).isEqualTo("user");
    assertThat(parts.isArray()).isTrue();
    assertThat(parts.get(0).path("type").stringValue()).isEqualTo("text");
    assertThat(parts.get(0).path("text").stringValue()).isEqualTo("balance this");
    assertThat(parts.get(1).path("type").stringValue()).isEqualTo("image_url");
    assertThat(parts.get(1).path("image_url").path("url").stringValue())
        .isEqualTo("data:image/jpeg;base64," + base64);
    assertThat(parts.get(1).path("image_url").path("detail").stringValue()).isEqualTo("low");
    assertThat(body.path("response_format").path("type").stringValue()).isEqualTo("json_object");
    assertThat(body.path("max_completion_tokens").intValue()).isEqualTo(150);
    assertThat(result.content()).isEqualTo("{\"temperature\":5,\"tint\":0}");
    assertThat(result.promptTokens()).isEqualTo(140);
  }

  @Test
  @DisplayName("B1-10 chatWithImage lỗi HTTP: exception không chứa base64 ảnh hay key")
  void chatWithImage_errorDoesNotLeakImageOrKey() {
    responseStatus = 400;
    responseBody = "{\"error\":{\"message\":\"bad image\"}}";
    byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x7A, 0x7B, 0x7C};
    String base64 = java.util.Base64.getEncoder().encodeToString(jpeg);

    assertThatThrownBy(
            () ->
                client(FAKE_KEY)
                    .chatWithImage(
                        List.of(new ChatMessage(ChatRole.USER, "x")), jpeg, ChatOptions.DEFAULT))
        .isInstanceOf(LlmClientException.class)
        .satisfies(
            ex -> assertThat(ex.getMessage()).doesNotContain(FAKE_KEY).doesNotContain(base64));
    assertThatThrownBy(
            () ->
                client(FAKE_KEY)
                    .chatWithImage(
                        List.of(new ChatMessage(ChatRole.SYSTEM, "only system")),
                        jpeg,
                        ChatOptions.DEFAULT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("UC57 ChatOptions 3 tham số → model mặc định, detail low")
  void chatWithImage_threeArgOptions_keepsDefaultModelAndLowDetail() {
    JsonNode body = sendImage(new ChatOptions(true, 0.2, 150));

    assertThat(body.path("model").stringValue()).isEqualTo("gpt-4o-mini");
    assertThat(sentDetail(body)).isEqualTo("low");
  }

  @Test
  @DisplayName("UC57 ChatOptions có model và detail riêng → body gửi đúng hai giá trị đó")
  void chatWithImage_customModelAndDetail() {
    JsonNode body = sendImage(new ChatOptions(true, 0.0, 400, "gpt-4o", "high"));

    assertThat(body.path("model").stringValue()).isEqualTo("gpt-4o");
    assertThat(sentDetail(body)).isEqualTo("high");
  }

  @Test
  @DisplayName("UC57 model rỗng → dùng model mặc định")
  void chatWithImage_blankModel_usesDefault() {
    JsonNode body = sendImage(new ChatOptions(false, null, null, " ", "auto"));

    assertThat(body.path("model").stringValue()).isEqualTo("gpt-4o-mini");
    assertThat(sentDetail(body)).isEqualTo("auto");
  }

  @ParameterizedTest
  @ValueSource(strings = {"medium", "HIGH", ""})
  @DisplayName("UC57 detail không hợp lệ → IllegalArgumentException, không gọi server")
  void chatWithImage_invalidDetail_throws(String detail) {
    ChatOptions options = new ChatOptions(false, null, null, null, detail);

    assertThatThrownBy(() -> sendImage(options)).isInstanceOf(IllegalArgumentException.class);
    assertThat(lastPath).isNull();
  }

  @Test
  @DisplayName("UC57 ChatResult ghi model server báo; server không báo thì ghi model đã gửi")
  void chat_customModel_isReported() {
    ChatOptions options = new ChatOptions(false, null, null, "gpt-4o", null);
    List<ChatMessage> messages = List.of(new ChatMessage(ChatRole.USER, "hi"));

    responseBody = "{\"model\":\"gpt-4o-2024-08-06\",\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
    assertThat(client(FAKE_KEY).chat(messages, options).model()).isEqualTo("gpt-4o-2024-08-06");

    responseBody = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
    assertThat(client(FAKE_KEY).chat(messages, options).model()).isEqualTo("gpt-4o");
  }

  @Test
  @DisplayName("gpt-6-luna, effort none → có reasoning_effort và temperature, không có max_tokens")
  void chat_reasoningModel_effortNone() {
    JsonNode body = sendChat("gpt-6-luna", "none");

    assertThat(body.path("model").stringValue()).isEqualTo("gpt-6-luna");
    assertThat(body.path("reasoning_effort").stringValue()).isEqualTo("none");
    assertThat(body.path("temperature").doubleValue()).isZero();
    assertThat(body.path("max_completion_tokens").intValue()).isEqualTo(180);
    assertThat(body.path("response_format").path("type").stringValue()).isEqualTo("json_object");
    assertThat(body.has("temperature")).isTrue();
    assertThat(body.has("max_tokens")).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"low", "medium", "high", "xhigh", "max"})
  @DisplayName("gpt-6-luna, effort khác none → có reasoning_effort, không có temperature")
  void chat_reasoningModel_otherEffort(String effort) {
    JsonNode body = sendChat("gpt-6-luna", effort);

    assertThat(body.path("reasoning_effort").stringValue()).isEqualTo(effort);
    assertThat(body.has("temperature")).isFalse();
    assertThat(body.path("max_completion_tokens").intValue()).isEqualTo(180);
  }

  @ParameterizedTest
  @ValueSource(strings = {"none", "low"})
  @DisplayName("gpt-4o-mini → không gửi reasoning_effort dù cấu hình mức nào, vẫn có temperature")
  void chat_nonReasoningModel(String effort) {
    JsonNode body = sendChat("gpt-4o-mini", effort);

    assertThat(body.has("reasoning_effort")).isFalse();
    assertThat(body.has("temperature")).isTrue();
    assertThat(body.path("max_completion_tokens").intValue()).isEqualTo(180);
    assertThat(body.has("max_tokens")).isFalse();
  }

  @Test
  @DisplayName("Model của lần gọi quyết định có gửi reasoning_effort, không phải model mặc định")
  void chatWithImage_reasoningModelPerCall() {
    JsonNode body = sendImage(new ChatOptions(true, 0.0, 400, "gpt-6-luna", "high"));

    assertThat(body.path("reasoning_effort").stringValue()).isEqualTo("none");
    assertThat(body.has("temperature")).isTrue();
    assertThat(sentDetail(body)).isEqualTo("high");
  }

  @ParameterizedTest
  @CsvSource({
    "gpt-6-luna, true", "gpt-5-mini, true", "o1, true", "o3-mini, true", "o4-mini, true",
    "gpt-4o-mini, false", "gpt-4o, false", "gpt-4.1-mini, false"
  })
  void supportsReasoningEffort_byModelFamily(String model, boolean expected) {
    assertThat(OpenAiLlmClient.supportsReasoningEffort(model)).isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(ints = {400, 401, 429, 500, 503})
  void non2xx_throwsClientExceptionWithoutKeyOrBody(int status) {
    responseStatus = status;
    responseBody = "{\"error\":{\"message\":\"Incorrect API key provided: " + FAKE_KEY + "\"}}";

    assertThatThrownBy(() -> client(FAKE_KEY).embed(List.of("x"), "text-embedding-3-small"))
        .isInstanceOf(LlmClientException.class)
        .hasMessageContaining("HTTP " + status)
        .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(FAKE_KEY));
    assertThatThrownBy(
            () -> client(FAKE_KEY).chat(List.of(new ChatMessage(ChatRole.USER, "câu hỏi bí mật"))))
        .isInstanceOf(LlmClientException.class)
        .satisfies(
            ex -> assertThat(ex.getMessage()).doesNotContain(FAKE_KEY).doesNotContain("câu hỏi"));
  }

  @Test
  void timeout_throwsClientException() {
    delayMillis = 1_500;

    OpenAiLlmClient client =
        new OpenAiLlmClient(
            new OpenAiProperties(
                FAKE_KEY, "gpt-4o-mini", null, baseUrl, Duration.ofMillis(300)));

    assertThatThrownBy(() -> client.chat(List.of(new ChatMessage(ChatRole.USER, "hello"))))
        .isInstanceOf(LlmClientException.class)
        .hasMessageContaining("timed out");
  }

  @Test
  void connectionRefused_throwsClientException() {
    server.stop(0);

    assertThatThrownBy(() -> client(FAKE_KEY).embed(List.of("x"), "text-embedding-3-small"))
        .isInstanceOf(LlmClientException.class);
  }

  @Test
  void malformedResponses_throwClientException() {
    responseBody = "not json";
    assertThatThrownBy(() -> client(FAKE_KEY).embed(List.of("x"), "m"))
        .isInstanceOf(LlmClientException.class);

    responseBody = "{\"data\":[]}";
    assertThatThrownBy(() -> client(FAKE_KEY).embed(List.of("x"), "m"))
        .isInstanceOf(LlmClientException.class);

    responseBody = "{\"choices\":[]}";
    assertThatThrownBy(() -> client(FAKE_KEY).chat(List.of(new ChatMessage(ChatRole.USER, "hi"))))
        .isInstanceOf(LlmClientException.class);
  }

  @Test
  void blankKey_isUnavailable_andNeverCallsServer() {
    OpenAiLlmClient blank = client("");
    OpenAiLlmClient missing = client(null);

    assertThat(blank.isAvailable()).isFalse();
    assertThat(missing.isAvailable()).isFalse();
    assertThat(client(FAKE_KEY).isAvailable()).isTrue();
    assertThatThrownBy(() -> blank.embed(List.of("x"), "m")).isInstanceOf(LlmClientException.class);
    assertThat(lastPath).isNull();
  }

  @Test
  void propertiesToString_masksKey() {
    OpenAiProperties properties = new OpenAiProperties(FAKE_KEY, "gpt-4o-mini", null, baseUrl, null);

    assertThat(properties.toString()).doesNotContain(FAKE_KEY);
    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(20));
  }

  /** Gửi một ảnh giả, trả body JSON server nhận được. */
  private JsonNode sendImage(ChatOptions options) {
    responseBody = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
    client(FAKE_KEY)
        .chatWithImage(
            List.of(new ChatMessage(ChatRole.USER, "x")), new byte[] {(byte) 0xFF, 1}, options);
    return JsonMapper.builder().build().readTree(lastBody);
  }

  private static String sentDetail(JsonNode body) {
    return body.path("messages")
        .get(0)
        .path("content")
        .get(1)
        .path("image_url")
        .path("detail")
        .stringValue();
  }

  private OpenAiLlmClient client(String key) {
    return client(key, "gpt-4o-mini", null);
  }

  private OpenAiLlmClient client(String key, String model, String reasoningEffort) {
    return new OpenAiLlmClient(
        new OpenAiProperties(key, model, reasoningEffort, baseUrl, Duration.ofSeconds(5)));
  }

  /** Gửi một chat văn bản với model mặc định và mức reasoning cho trước, trả body server nhận được. */
  private JsonNode sendChat(String model, String reasoningEffort) {
    responseBody = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
    client(FAKE_KEY, model, reasoningEffort)
        .chat(List.of(new ChatMessage(ChatRole.USER, "hi")), new ChatOptions(true, 0.0, 180));
    return JsonMapper.builder().build().readTree(lastBody);
  }

  private void handle(HttpExchange exchange) throws IOException {
    lastMethod = exchange.getRequestMethod();
    lastPath = exchange.getRequestURI().getPath();
    lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
    lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    if (delayMillis > 0) {
      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
      }
    }
    byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    try {
      exchange.sendResponseHeaders(responseStatus, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    } catch (IOException ignored) {
      // client đã đóng kết nối (ca timeout)
    } finally {
      exchange.close();
    }
  }
}
