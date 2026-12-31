package com.fa26se088.filmlink.client.llm;

import java.util.List;
import java.util.Objects;

/**
 * LLM API (SRS 4.1) cho domain {@code ai}: tạo embedding và gọi chat completion.
 *
 * <p>Service chỉ biết interface này; URL, header, định dạng JSON của nhà cung cấp nằm trong bản
 * thật ({@link OpenAiLlmClient}). Test dùng {@code @MockitoBean LlmClient}, không gọi Internet.
 *
 * <p>Lỗi mạng, HTTP khác 2xx, quá thời gian chờ hoặc response không đọc được đều ném {@link
 * LlmClientException}. Message của exception không chứa API key, không chứa nội dung câu hỏi.
 */
public interface LlmClient {

  /**
   * Client có đủ cấu hình để gọi nhà cung cấp hay không (ví dụ API key trống thì {@code false}).
   * Service kiểm trước khi gọi {@link #embed} / {@link #chat}; {@code false} thì dùng câu trả lời
   * dự phòng.
   */
  boolean isAvailable();

  /**
   * Tạo embedding cho từng đoạn văn bản, cùng thứ tự với {@code texts}.
   *
   * @param texts các đoạn văn bản, không rỗng
   * @param model tên model embedding (tham số hệ thống {@code EMBEDDING_MODEL})
   * @throws LlmClientException khi gọi thất bại hoặc số vector trả về khác số đoạn văn bản
   */
  EmbeddingResult embed(List<String> texts, String model);

  /**
   * Gọi chat completion với model chat cấu hình sẵn ({@code filmlink.ai.openai.chat-model}).
   *
   * @param messages hội thoại theo thứ tự thời gian, thường bắt đầu bằng một message {@code SYSTEM}
   * @throws LlmClientException khi gọi thất bại hoặc response không có nội dung
   */
  default ChatResult chat(List<ChatMessage> messages) {
    return chat(messages, ChatOptions.DEFAULT);
  }

  /**
   * Gọi chat completion với tuỳ chọn riêng (ví dụ ép trả JSON cho profile scan / in, UC77).
   *
   * @param messages hội thoại theo thứ tự thời gian, thường bắt đầu bằng một message {@code SYSTEM}
   * @param options tuỳ chọn; {@link ChatOptions#DEFAULT} giữ đúng hành vi của {@link #chat(List)}
   * @throws LlmClientException khi gọi thất bại hoặc response không có nội dung
   */
  ChatResult chat(List<ChatMessage> messages, ChatOptions options);

  /**
   * Gọi chat completion có kèm một ảnh JPEG (model chat phải đọc được ảnh, ví dụ {@code
   * gpt-6-luna}). Ảnh được gắn vào message {@code USER} <b>cuối cùng</b>; các message khác gửi như
   * {@link #chat(List, ChatOptions)}. F-27 (UC78) dùng để gợi ý cân bằng màu.
   *
   * @param messages hội thoại, phải có ít nhất một message {@code USER}
   * @param jpeg ảnh JPEG (nên nhỏ, ví dụ cạnh dài 512 px), không rỗng
   * @param options tuỳ chọn như {@link #chat(List, ChatOptions)}
   * @throws LlmClientException khi gọi thất bại hoặc response không có nội dung; message không chứa
   *     dữ liệu ảnh hay API key
   * @throws IllegalArgumentException khi {@code options.imageDetail()} không hợp lệ
   */
  ChatResult chatWithImage(List<ChatMessage> messages, byte[] jpeg, ChatOptions options);

  /**
   * Tuỳ chọn của một lần chat completion.
   *
   * @param jsonObject {@code true} thì yêu cầu model trả một object JSON hợp lệ ({@code
   *     response_format = json_object}); system prompt phải nhắc tới JSON
   * @param temperature nhiệt độ lấy mẫu; {@code null} = mặc định của client. Bị bỏ qua khi model đang
   *     bật reasoning (xem {@link OpenAiLlmClient})
   * @param maxTokens số token output tối đa ({@code max_completion_tokens}, tính cả token reasoning);
   *     {@code null} = không giới hạn thêm (mặc định của nhà cung cấp)
   * @param model model chat riêng cho lần gọi này; {@code null} hoặc rỗng = model chat cấu hình sẵn
   * @param imageDetail độ chi tiết ảnh của {@link #chatWithImage}: {@code low}, {@code high} hoặc
   *     {@code auto}; {@code null} = {@code low}. {@link #chat(List, ChatOptions)} bỏ qua giá trị này
   */
  record ChatOptions(
      boolean jsonObject,
      Double temperature,
      Integer maxTokens,
      String model,
      String imageDetail) {

    /** Văn bản tự do, nhiệt độ mặc định của client, không giới hạn token output. */
    public static final ChatOptions DEFAULT = new ChatOptions(false, null, null);

    /** Model chat cấu hình sẵn, ảnh gửi ở {@code detail = low}. */
    public ChatOptions(boolean jsonObject, Double temperature, Integer maxTokens) {
      this(jsonObject, temperature, maxTokens, null, null);
    }
  }

  /** Vai trò của một message trong chat completion. */
  enum ChatRole {
    SYSTEM,
    USER,
    ASSISTANT
  }

  /** Một message gửi cho model chat. */
  record ChatMessage(ChatRole role, String content) {

    public ChatMessage {
      Objects.requireNonNull(role, "role");
      Objects.requireNonNull(content, "content");
    }
  }

  /**
   * Kết quả embedding.
   *
   * @param vectors một vector cho mỗi đoạn văn bản, cùng thứ tự với input
   * @param model model nhà cung cấp báo đã dùng
   * @param promptTokens số token input nhà cung cấp tính; {@code null} nếu không có
   */
  record EmbeddingResult(List<float[]> vectors, String model, Integer promptTokens) {}

  /**
   * Kết quả chat completion.
   *
   * @param content nội dung trả lời của model
   * @param model model nhà cung cấp báo đã dùng
   * @param promptTokens số token input; {@code null} nếu không có
   * @param completionTokens số token output; {@code null} nếu không có
   */
  record ChatResult(String content, String model, Integer promptTokens, Integer completionTokens) {}
}
